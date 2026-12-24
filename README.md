# mac-android-bluetooth (MacBLE)

2016년쯤 쓰던 오래된 안드로이드 폰과 맥북을 **Bluetooth Low Energy(BLE)** 로 연결해
텍스트 메시지를 주고받는 테스트 앱입니다.

- **안드로이드 앱** (Kotlin, Jetpack Compose): BLE **중앙(Central)** 역할.
  서비스 UUID 로 기기를 스캔 → 목록에서 선택해 연결 → 메시지 보내기 / 받은 메시지 표시.
- **맥북 서버** (`mac_server.py`, Python): BLE **주변기기(Peripheral)** 역할.
  같은 서비스 UUID 로 광고하고, 폰이 보낸 메시지를 터미널에 출력한 뒤 같은 내용을 알림(notify)으로 되돌려 줍니다(에코 서버).

> 맥북이 회사 컴퓨터라 USB 로 폰을 연결할 수 없어서, APK 는 GitHub Actions 가 빌드해
> **GitHub Release 자산**으로 올립니다. 폰 브라우저에서 아래 링크로 바로 내려받아 설치합니다.

## APK 다운로드 (폰 브라우저에서 열기)

- **v0.1.0 debug APK**:
  <https://github.com/hoonyplus/mac-android-bluetooth/releases/download/v0.1.0/macble-v0.1.0-debug.apk>
- 릴리스 목록: <https://github.com/hoonyplus/mac-android-bluetooth/releases>

### 폰에 설치하기

1. 안드로이드 폰의 브라우저(Chrome 등)에서 위 APK 링크를 엽니다.
   (같은 Wi-Fi 가 아니어도 LTE/5G 로 다운로드됩니다.)
2. 내려받은 `macble-v0.1.0-debug.apk` 를 누릅니다.
3. "출처를 알 수 없는 앱 설치" 또는 "이 출처의 앱 설치 허용" 안내가 나오면
   **브라우저(또는 파일 관리자)** 에게 설치 허용을 켜 줍니다.
   (Play 프로텍트가 "알 수 없는 앱" 경고를 띄우면 "무시하고 설치"/"설치" 선택)
4. 설치 후 앱 서랍에서 **MacBLE** 을 엽니다.

## 사용 순서 (3단계)

1. **맥북**: 터미널에서 `python3 mac_server.py` 를 실행해 광고를 시작합니다.
2. **폰**: MacBLE 앱에서 **스캔 시작** → 목록에 뜬 `MacBLE` (RSSI 표시)을 누르면 연결됩니다.
3. **폰**: 상태가 "메시지 준비 완료"가 되면 메시지를 입력해 **보내기** —
   맥 터미널에 출력되고, 같은 내용이 앱의 "맥" 메시지로 되돌아옵니다.

## 맥북 쪽 준비 (macOS)

```bash
pip install bless
# 또는
pip3 install -r requirements.txt

python3 mac_server.py
```

- `bleak` 은 GATT **클라이언트** 전용 라이브러리라 peripheral(광고·GATT 서버) 모드가 없습니다.
  그래서 맥북 쪽 peripheral 은 **bless**(`pip install bless`)로 구현했습니다.
  bless 가 bleak 을 함께 설치합니다.
- **macOS 블루투스 권한**: 처음 실행 때 터미널에 블루투스 접근 권한을 물으면 **허용**합니다.
  물어보지 않고 광고가 안 되면
  `시스템 설정 → 개인정보 보호 및 보안 → Bluetooth` 에서 사용하는 터미널(iTerm, Terminal 등)을 켜 줍니다.
- 종료는 `Ctrl+C`.
- 광고 이름은 `MacBLE` 입니다(안드로이드 폰이 이름으로도 찾을 수 있게 짧게 정했습니다).

## 통신 규격 (고정 UUID)

| 항목 | UUID | 방향 |
| --- | --- | --- |
| 서비스 | `8F2D0001-6A4B-4C1E-9D3A-1B2C3D4E5F60` | 광고·검색 |
| 쓰기 캐릭터리스틱 | `8F2D0002-6A4B-4C1E-9D3A-1B2C3D4E5F60` | 폰 → 맥 (UTF-8 텍스트) |
| 알림 캐릭터리스틱 | `8F2D0003-6A4B-4C1E-9D3A-1B2C3D4E5F60` | 맥 → 폰 (notify, 같은 내용 에코) |

- 앱은 연결 후 MTU 247 을 요청하고, 메시지를 UTF-8 바이트로 바꿔 `MTU-3` 바이트씩 잘라 씁니다.
  (오래된 폰의 기본 MTU 23 이어도 20바이트씩 순서대로 전송됩니다.)
- 알림 구독(CCCD `00002902-...` 쓰기)이 끝나야 앱의 보내기 버튼이 활성화됩니다.

## 안드로이드 권한

- **Android 12 (API 31) 이상**: `BLUETOOTH_SCAN`, `BLUETOOTH_CONNECT` 를 런타임에 요청합니다.
- **Android 11 (API 30) 이하**: `ACCESS_FINE_LOCATION` 을 런타임에 요청하고,
  **위치 서비스(GPS)가 켜져 있어야** BLE 스캔 결과가 들어옵니다. 꺼져 있으면 앱이 설정 화면을 열어 줍니다.
- BLE 를 지원하지 않는 기기에서는 안내 문구를 보여 줍니다.

## 빌드 (GitHub Actions)

워크플로: `.github/workflows/build.yml`

- `main` 에 push: debug APK 빌드 + 워크플로 artifact 업로드(릴리스는 만들지 않음).
- `v*` 태그 push: 빌드 후 **GitHub Release** 를 만들고 `macble-<태그>-debug.apk` 를 자산으로 첨부.
  (이미 있는 태그면 자산을 덮어씁니다.)
- 수동 실행(`workflow_dispatch`)의 `release_tag` 입력값으로도 릴리스를 만들 수 있습니다.

```bash
# 예: 새 버전 릴리스
git tag v0.1.0
git push origin v0.1.0
```

로컬 빌드(Android SDK + JDK 17 필요):

```bash
./gradlew assembleDebug
# 결과: app/build/outputs/apk/debug/app-debug.apk
```

- minSdk 21 (Android 5.0) / compileSdk·targetSdk 34
- Kotlin 2.0.20, AGP 8.5.2, Gradle 8.7 (wrapper 포함), Jetpack Compose

## 폴더 구조

```
app/                              안드로이드 앱 (Kotlin + Compose)
  src/main/java/com/hoonyplus/macble/
    BleConstants.kt               UUID 상수
    BleManager.kt                 BLE 스캔·연결·쓰기·알림 처리
    MainActivity.kt               화면(Compose)
mac_server.py                     맥북 BLE peripheral 에코 서버 (bless)
requirements.txt                  맥북 쪽 파이썬 의존성
.github/workflows/build.yml       APK 빌드 + GitHub Release
```

## 문제 해결

- **목록에 MacBLE 이 안 보임**: 맥에서 `mac_server.py` 가 "광고를 시작했습니다" 로 떠 있는지,
  맥 블루투스가 켜져 있는지 확인. 폰의 블루투스도 켜져 있어야 합니다.
  Android 11 이하면 위치 서비스(GPS)가 켜져 있어야 스캔이 됩니다. 잠시 후 다시 "스캔 시작".
- **연결은 되는데 메시지 준비가 안 됨**: 앱을 다시 열어 스캔·연결을 반복해 보세요.
  맥 터미널에 `폰 연결됨` 이 뜨는지 확인합니다.
- **맥에서 광고가 시작되지 않음**: 터미널에 블루투스 권한을 주지 않아서일 수 있습니다.
  `시스템 설정 → 개인정보 보호 및 보안 → Bluetooth` 에서 터미널을 켜고 다시 실행하세요.
- **실기기 테스트 범위**: 이 저장소는 APK 빌드·릴리스 첨부까지 자동으로 검증되었고,
  실제 폰과 맥북에서의 BLE 송수신은 실기기에서 직접 확인해야 합니다.

## 갤럭시 S7 (SM-G930S) LineageOS 설치 도우미 (Windows)

`s7-lineageos/` 폴더에 Windows용 설치 도우미(`run.bat` + `setup-s7-lineage.ps1` + `README.md`)가 있습니다.
갤럭시 S7(`SM-G930S` / `herolte`)을 LineageOS 17.1 (Android 10) 또는 18.1 (Android 11)로 올려
`BluetoothHidDevice`(Android 9+)를 쓰기 위한 사전 백업 · 파일 점검 · adb 전송 · 설치 검증 자동화입니다.
→ [s7-lineageos/README.md](s7-lineageos/README.md)
