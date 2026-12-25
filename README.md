# mac-android-bluetooth (MacBLE) v0.2.0

안드로이드 폰(Galaxy S7, LineageOS 18.1 / Android 11)을 **순정 블루투스 HID 키보드**로 만들어
맥북에 키 입력을 보내고, **Slack Socket Mode**로 특정 채널의 새 메시지를 받아 자동으로 타이핑하는 앱입니다.

- **맥북에는 아무것도 설치하지 않습니다.** (v0.1.0 의 BLE GATT 서버 `mac_server.py` 는 [legacy/](legacy/README.md) 로 이동)
- 폰의 `BluetoothHidDevice`(API 28+)로 USB HID 부트 키보드를 등록하면,
  맥북이 이를 평범한 블루투스 키보드처럼 페어링해 인식합니다.
- Slack 수신은 앱을 켜 둔 동안(포그라운드 서비스) 화면이 꺼져도 유지됩니다.

## APK 다운로드 (폰 브라우저에서 열기)

- **v0.2.0 debug APK**:
  <https://github.com/hoonyplus/mac-android-bluetooth/releases/download/v0.2.0/macble-v0.2.0-debug.apk>
- 릴리스 목록: <https://github.com/hoonyplus/mac-android-bluetooth/releases>
- v0.1.0 (Android 8 BLE GATT 레거시): <https://github.com/hoonyplus/mac-android-bluetooth/releases/tag/v0.1.0>

### 폰에 설치하기

1. 안드로이드 폰의 브라우저(Chrome 등)에서 위 APK 링크를 엽니다.
2. 내려받은 `macble-v0.2.0-debug.apk` 를 누릅니다.
3. "출처를 알 수 없는 앱 설치" 안내가 나오면 브라우저에게 설치 권한을 허용합니다.
   (Play 프로텍트 경고가 뜨면 "설치" 선택)
4. 앱 서랍에서 **MacBLE** 을 엽니다.

## 사용 순서

### 1) HID 키보드 시작 → 맥북 페어링

1. 폰에서 MacBLE 앱을 열고 **HID 시작** 을 누릅니다.
   - 상태가 `등록됨 — 연결 대기` 가 되면 폰이 블루투스 HID 키보드로 등록된 것입니다.
2. **폰 검색 가능하게** 를 누릅니다(300초 동안 폰이 검색됩니다).
3. 맥북: **시스템 설정 → Bluetooth** 에서 이 폰(예: `Galaxy S7`, LineageOS 기기 이름)을 선택해 연결합니다.
   - 처음 한 번은 폰 화면에 페어링 요청 창이 뜰 수 있습니다 → 허용/페어링.
   - 앱 상태가 `HID 등록: 등록됨 — 연결됨`, `연결된 MacBook: <기기명>` 이 되면 준비 완료입니다.
4. 맥북에서 텍스트 편집기를 열어 두고 앱의 **수동 전송 테스트** 로 확인합니다.
   - 텍스트 입력 + **Send** / **Send + Enter**
   - **Enter** / **Backspace** / **Esc**
   - 단축키 테스트: **Cmd+K**, **Cmd+Space**, **Ctrl+C**

> **한글 주의**: USB HID 키보드는 하드웨어 키 위치(US 배열 스캔코드)만 보냅니다.
> 맥북 입력 소스를 **영문(ABC)** 으로 둔 상태에서 영문·숫자·기호·명령어가 전송됩니다.
> 한글 등 US 배열에 없는 문자는 전송하지 않고 로그에 건너뛴 개수를 표시합니다.
> (두벌식 매핑은 `HidKeyMap.kt` 에 별도로 추가할 수 있게 분리해 두었습니다.)

### 2) Slack Socket Mode 수신 (선택)

Slack 앱 설정이 필요합니다.

1. Slack API 사이트(<https://api.slack.com/apps>)에서 앱을 만들고:
   - **Socket Mode** ON
   - **App-Level Token** 생성 (스코프 `connections:write`) → `xapp-…`
   - **OAuth & Permissions** 에서 Bot Token 확인 → `xoxb-…`, 봇을 메시지를 받을 채널에 초대
   - 채널 ID 확인 (`C…`, 채널 정보/URL 에서 확인)
2. MacBLE 앱의 **Slack Socket Mode 수신** 영역에
   - `App-Level Token (xapp-...)`
   - `Bot Token (xoxb-..., 저장만 함)` — 저장만 하며 수신에는 App-Level Token 만 사용합니다
   - `Channel ID (C...)`
   - `수신 메시지 입력 후 자동 Enter` 체크박스
   를 입력하고 오른쪽 스위치를 **ON** 합니다.
3. 연결되면 상태가 `Slack Socket Mode: 연결됨` 이 되고, 해당 채널에 (봇이 아닌 사람이) 새로 보낸 메시지가
   MacBook 에 HID 키보드로 자동 입력됩니다(+ 자동 Enter 옵션).
   - `bot_id` 가 있거나 `subtype` 이 있는 메시지, 다른 채널 메시지는 무시합니다.
   - 연결은 30초마다 `{"type":"ping"}` 을 보내 유지하고, 끊기면 새 WSS URL 로 자동 재연결합니다.
   - 화면이 꺼져도 유지되도록 **Foreground Service**(`connectedDevice`)로 동작합니다.
     Android 13+ 에서는 알림 권한(`POST_NOTIFICATIONS`)을 허용해야 상태 알림이 보입니다.

토큰은 앱 내부 저장소(SharedPreferences, `allowBackup=false`)에만 저장하고 로그·화면·저장소에 남기지 않습니다.

## 구현 요약

### HID 키보드 (`HidKeyboardManager.kt`, `HidKeyMap.kt`)

- `BluetoothProfile.HID_DEVICE` 프록시 획득 → `registerApp(sdp, …)` →
  호스트 연결 콜백(`onConnectionStateChanged`) → `sendReport(device, 0, 8바이트)`
- 표준 USB HID 부트 키보드 리포트 디스크립터 등록 (입력 8바이트: Modifier, Reserved, Key1~Key6, LED 출력 1바이트)
- Subclass: `SUBCLASS1_KEYBOARD`, SDP 이름: `MacBLE Keyboard`
- 키 전송: key down 보고서 → 24ms → key up(모두 0) 보고서 → 12ms + 키 간 8ms 간격 (맥북 키 유실 방지)
- 매핑: US 배열 ASCII(영문 대/소문자, 숫자, 기호, 공백, Tab, Enter, Backspace, Esc),
  단축키 파서(`CMD+K`, `CMD+SPACE`, `CTRL+C`, `CMD+SHIFT+Z`, `OPT+LEFT`, `F1`~`F12` 등)
- 모든 키 입력은 하나의 Mutex 로 직렬화해 수동 입력과 Slack 입력이 섞이지 않습니다.

### Slack Socket Mode (`SlackSocketManager.kt`)

- `POST https://slack.com/api/apps.connections.open` (Bearer `xapp-…`) → `url`(wss://…)
- OkHttp WebSocket 연결, 30초마다 `{"type":"ping"}` (프로토콜 ping 도 30초)
- 수신한 모든 envelope 는 `{"envelope_id": "..."}` 로 즉시 ACK
- `events_api` → `payload.event`: `type == "message"`, `channel == Channel ID`, `bot_id` 없음, `subtype` 없음, 비어 있지 않은 `text` 만 처리
- `event_id` 중복 제거(최근 200건), `disconnect`·`pong.refresh_requested` 시 재연결
- 지수 백오프(1→2→4→8→16→30초)로 재연결, 토큰 오류는 재시도하지 않고 오류 표시

### 권한

- Android 12 (API 31) 이상: `BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN` 런타임 요청
- Android 13 (API 33) 이상: `POST_NOTIFICATIONS` 런타임 요청
- Android 11 (API 30) 이하: `BLUETOOTH`, `BLUETOOTH_ADMIN` (설치 시 부여, 런타임 요청 없음)
- `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `INTERNET`

## 빌드 (GitHub Actions)

워크플로: `.github/workflows/build.yml`

- `main` push: 단위 테스트 → debug APK 빌드 → 워크플로 artifact 업로드(릴리스 없음)
- `v*` 태그 push: 빌드 후 **GitHub Release** 생성 + `macble-<태그>-debug.apk` 자산 첨부
- 수동 실행(`workflow_dispatch`)의 `release_tag` 입력으로도 릴리스 생성 가능

```bash
git tag v0.2.0
git push origin v0.2.0
```

로컬 빌드(JDK 17 + Android SDK platform 34):

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
# 결과: app/build/outputs/apk/debug/app-debug.apk
```

- minSdk 28 (Android 9) / compileSdk·targetSdk 34
- Kotlin 2.0.20, AGP 8.5.2, Gradle 8.7, Jetpack Compose, OkHttp 4.12.0

## 폴더 구조

```
app/src/main/java/com/hoonyplus/macble/
  MainActivity.kt          화면(Compose): 상태, 수동 테스트, Slack 설정, 로그
  MacBleApp.kt             Application + AppContainer (HID/Slack/설정/로그 공유)
  HidKeyboardManager.kt    BluetoothHidDevice 등록·연결·전송
  HidKeyMap.kt             US 배열 HID 키 매핑, 단축키 파서, 리포트 생성
  SlackSocketManager.kt    apps.connections.open + WebSocket + 이벤트 처리
  MacBleService.kt         Foreground Service (connectedDevice)
  AppPrefs.kt              Slack 설정 저장 (SharedPreferences)
  LogStore.kt              화면 로그 (최근 300줄)
app/src/test/java/com/hoonyplus/macble/HidKeyMapTest.kt  키 매핑 단위 테스트
legacy/mac_server.py       (레거시) Android 8 BLE GATT 서버 — 지금은 불필요
s7-lineageos/              (참고) Galaxy S7 LineageOS 설치 도우미 (Windows)
.github/workflows/build.yml
```

## 문제 해결

- **`HID 앱 등록 요청이 거부되었습니다`**: 블루투스가 켜져 있는지 확인 후 다시 **HID 시작**.
  앱 권한(블루투스)을 거부했다면 시스템 설정 → 앱 → MacBLE → 권한에서 허용하세요.
- **맥북 블루투스 목록에 폰이 안 보임**: **폰 검색 가능하게** 를 누른 뒤 300초 안에 맥북에서 검색하세요.
  이미 예전에 페어링한 기록이 있으면 맥북/폰 양쪽에서 기존 페어링을 지우고 다시 연결하세요.
- **키가 일부 안 들어감**: 맥북 입력 소스가 영문(ABC)인지 확인하세요. 한글 입력 소스에서는 다른 글자가 되거나 무시됩니다.
- **Slack 이벤트가 안 옴**: 
  - App-Level Token 이 `xapp-` 로 시작하고 `connections:write` 스코프가 있는지
  - Channel ID 가 `C…` 로 시작하는지, 봇이 그 채널에 초대돼 있는지
  - 앱이 **Socket Mode** 가 켜진 Slack 앱인지 확인하세요.
  로그 영역에 `Socket Mode 연결됨`, `hello 수신`, `메시지 수신` 이 순서대로 찍히는지 보세요.
- **실기기 테스트 범위**: 이 저장소는 단위 테스트(키 매핑)와 APK 빌드·릴리스까지 자동 검증됩니다.
  실제 Galaxy S7(LineageOS 18.1)과 MacBook 사이의 Bluetooth HID 페어링·입력,
  실제 Slack 워크스페이스에서의 Socket Mode 수신은 실기기에서 직접 확인해야 합니다.

## 갤럭시 S7 (SM-G930S) LineageOS 설치 도우미 (Windows)

`s7-lineageos/` 폴더에 Windows용 설치 도우미(`run.bat` + `setup-s7-lineage.ps1` + `README.md`)가 있습니다.
갤럭시 S7(`SM-G930S` / `herolte`)을 LineageOS 17.1 (Android 10) 또는 18.1 (Android 11)로 올려
`BluetoothHidDevice`(Android 9+)를 쓰기 위한 사전 백업 · 파일 점검 · adb 전송 · 설치 검증 자동화입니다.
→ [s7-lineageos/README.md](s7-lineageos/README.md)
