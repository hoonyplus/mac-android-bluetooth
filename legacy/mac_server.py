#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""mac_server.py — 맥북 쪽 BLE 주변기기(Peripheral) 에코 서버.

안드로이드 앱(MacBLE)과 같은 서비스 UUID 로 광고하고,
쓰기 캐릭터리스틱으로 받은 텍스트를 터미널에 출력한 뒤
같은 내용을 알림(notify) 캐릭터리스틱으로 되돌려 보낸다.

참고: Python 의 bleak 은 GATT '클라이언트' 전용이라 peripheral(광고·GATT 서버)
모드가 없다. 그래서 peripheral 쪽은 bless 라이브러리를 사용한다.
(bless 는 내부적으로 bleak 을 함께 설치한다.)

설치·실행:
    pip install bless
    python3 mac_server.py

macOS 에서는 터미널(또는 실행 앱)에 블루투스 권한을 줘야 한다:
    시스템 설정 → 개인정보 보호 및 보안 → Bluetooth → 터미널(또는 iTerm 등) 켜기

종료: Ctrl+C
"""
from __future__ import annotations

import asyncio
import signal
import sys
from datetime import datetime
from typing import Any, Optional

try:
    from bless import (
        BlessServer,
        GATTAttributePermissions,
        GATTCharacteristicProperties,
    )
except ImportError:
    print(
        "bless 가 설치되어 있지 않습니다.\n"
        "  pip install bless\n"
        "를 먼저 실행한 뒤 다시 실행하세요.",
        file=sys.stderr,
    )
    raise SystemExit(1)

# 안드로이드 앱(BleConstants.kt)과 같은 고정 UUID
SERVICE_UUID = "8F2D0001-6A4B-4C1E-9D3A-1B2C3D4E5F60"
WRITE_CHAR_UUID = "8F2D0002-6A4B-4C1E-9D3A-1B2C3D4E5F60"
NOTIFY_CHAR_UUID = "8F2D0003-6A4B-4C1E-9D3A-1B2C3D4E5F60"

# 안드로이드 앱이 이름으로도 찾을 수 있게 짧게 둔다 (macOS 광고 길이 제한)
DEVICE_NAME = "MacBLE"


def now() -> str:
    return datetime.now().strftime("%H:%M:%S")


class EchoServer:
    """쓰기로 받은 메시지를 터미널에 출력하고 알림으로 되돌려 보낸다."""

    def __init__(self) -> None:
        self.loop: Optional[asyncio.AbstractEventLoop] = None
        self.server: Optional[BlessServer] = None

    def read_request(self, characteristic: Any, **kwargs: Any) -> bytearray:
        value = getattr(characteristic, "value", None)
        return bytearray(value) if value is not None else bytearray()

    def write_request(self, characteristic: Any, value: Any, **kwargs: Any) -> None:
        data = bytes(value) if value is not None else b""
        text = data.decode("utf-8", errors="replace")
        print(f"[{now()}] <- 폰: {text!r} ({len(data)} bytes)")
        sys.stdout.flush()

        # CoreBluetooth 콜백은 별도 큐에서 오므로 asyncio 루프 스레드로 넘겨 에코한다.
        loop = self.loop
        if loop is not None and loop.is_running():
            loop.call_soon_threadsafe(self.echo_back, data)
        else:
            self.echo_back(data)

    def echo_back(self, data: bytes) -> None:
        server = self.server
        if server is None:
            return
        try:
            characteristic = server.get_characteristic(NOTIFY_CHAR_UUID)
            if characteristic is not None:
                characteristic.value = bytearray(data)
            ok = server.update_value(SERVICE_UUID, NOTIFY_CHAR_UUID)
            text = data.decode("utf-8", errors="replace")
            if ok:
                print(f"[{now()}] -> 폰(에코): {text!r} ({len(data)} bytes)")
            else:
                print(f"[{now()}] ! 알림 전송 실패 (구독 중인 폰이 없거나 전송 큐가 가득 참)")
            sys.stdout.flush()
        except Exception as exc:  # noqa: BLE001
            print(f"[{now()}] ! 에코 전송 오류: {exc}", file=sys.stderr)
            sys.stderr.flush()


async def monitor_connection(server: BlessServer) -> None:
    """폰 연결(알림 구독) 상태 변화를 터미널에 알린다."""
    was_connected = False
    while True:
        try:
            connected = await server.is_connected()
        except Exception:  # noqa: BLE001
            connected = False
        if connected != was_connected:
            print(f"[{now()}] {'폰 연결됨' if connected else '폰 연결 해제됨'}")
            sys.stdout.flush()
            was_connected = connected
        await asyncio.sleep(1.0)


async def run() -> None:
    loop = asyncio.get_running_loop()
    echo = EchoServer()
    server = BlessServer(name=DEVICE_NAME, loop=loop)
    echo.server = server
    echo.loop = loop

    server.read_request_func = echo.read_request
    server.write_request_func = echo.write_request

    # 서비스 + 캐릭터리스틱 등록
    await server.add_new_service(SERVICE_UUID)

    # 폰 -> 맥 : 텍스트 쓰기
    await server.add_new_characteristic(
        SERVICE_UUID,
        WRITE_CHAR_UUID,
        GATTCharacteristicProperties.write,
        None,
        GATTAttributePermissions.writeable,
    )

    # 맥 -> 폰 : 읽기 + 알림(notify)
    await server.add_new_characteristic(
        SERVICE_UUID,
        NOTIFY_CHAR_UUID,
        GATTCharacteristicProperties.read | GATTCharacteristicProperties.notify,
        None,
        GATTAttributePermissions.readable,
    )

    await server.start()

    print("=" * 62)
    print(" MacBLE 에코 서버가 광고를 시작했습니다.")
    print(f" 기기 이름     : {DEVICE_NAME}")
    print(f" 서비스 UUID   : {SERVICE_UUID}")
    print(f" 쓰기(폰→맥)   : {WRITE_CHAR_UUID}")
    print(f" 알림(맥→폰)   : {NOTIFY_CHAR_UUID}")
    print("-" * 62)
    print(" 1) 안드로이드 폰 앱(MacBLE)에서 '스캔 시작'")
    print(" 2) 목록의 MacBLE 을 눌러 연결")
    print(" 3) 앱에서 메시지를 보내면 여기에 출력되고 같은 내용이 폰으로 에코됩니다.")
    print(" 종료: Ctrl+C")
    print("=" * 62)
    sys.stdout.flush()

    stop_event = asyncio.Event()
    for sig in (signal.SIGINT, signal.SIGTERM):
        try:
            loop.add_signal_handler(sig, stop_event.set)
        except (NotImplementedError, RuntimeError):
            pass

    monitor_task = asyncio.create_task(monitor_connection(server))
    try:
        await stop_event.wait()
    finally:
        monitor_task.cancel()
        try:
            await server.stop()
        except Exception:  # noqa: BLE001
            pass
        print(f"[{now()}] 광고를 멈추고 종료합니다.")


if __name__ == "__main__":
    try:
        asyncio.run(run())
    except KeyboardInterrupt:
        print("\n종료합니다.")
