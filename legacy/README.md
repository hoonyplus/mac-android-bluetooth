# legacy — Android 8.0용 BLE GATT 메시지 앱 (v0.1.0)

이 폴더는 **v0.1.0** 의 레거시 자료입니다. 지금은 필요 없습니다.

- `mac_server.py`: 맥북에서 BLE **주변기기(Peripheral)** 로 광고하며 폰이 보낸 메시지를 터미널에 출력하는
  Python 서버(bless 사용). v0.1.0 앱(BLE Central)과 고정 UUID
  `8F2D0001-6A4B-4C1E-9D3A-1B2C3D4E5F60` 로 통신했습니다.
- `requirements.txt`: `bless` 설치용.

**Android 11 (LineageOS 18.1) 이상에서는 맥북에 아무것도 설치할 필요가 없습니다.**
v0.2.0 부터 폰이 순정 블루투스 HID 키보드(`BluetoothHidDevice`)로 동작합니다.

v0.1.0 APK(레거시 BLE 앱)는 아래 릴리스에 남아 있습니다:
<https://github.com/hoonyplus/mac-android-bluetooth/releases/tag/v0.1.0>
