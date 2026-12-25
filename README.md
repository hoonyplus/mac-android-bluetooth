# mac-android-bluetooth (MacBLE) v0.2.4

안드로이드 폰(Galaxy S7, LineageOS 18.1 / Android 11)을 **순정 블루투스 HID 키보드**로 만들어
맥북에 키 입력을 보내고, **Slack Socket Mode**로 특정 채널의 새 메시지를 받아 자동으로 타이핑하는 앱입니다.

- **맥북에는 아무것도 설치하지 않습니다.** (v0.1.0 의 BLE GATT 서버 `mac_server.py` 는 [legacy/](legacy/README.md) 로 이동)
- 폰의 `BluetoothHidDevice`(API 28+)로 USB HID 부트 키보드를 등록하면,
  맥북이 이를 평범한 블루투스 키보드처럼 페어링해 인식합니다.
- Slack 수신은 앱을 켜 둔 동안(포그라운드 서비스) 화면이 꺼져도 유지됩니다.

## v0.2.4 변경 사항 — Apple(iOS·macOS) HID 호환 수정

증상: 맥북에서 `연결됨 → 프로토콜 모드: Report → 즉시 해제됨` (아이폰에서도 동일). 원인은 기기의 `BluetoothHidDevice` 등록 내용이 Apple HID 호스트가 요구하는 형식과 맞지 않던 것입니다.

- **Report ID 1 추가 (`0x85, 0x01`)**: 디스크립터 Collection(Application) 바로 뒤에 Report ID 1을 선언하고, `sendReport(device, 1, …)` · `replyReport(…, id)` 도 Report ID 1을 사용합니다.
  - Report ID 가 없는 디스크립터는 iOS HID 호스트가 키 입력을 무시하거나 거부하는 사례가 확인되어 있습니다(전자공학 StackExchange "BLE HID Keyboard Device for iOS" 채택 답변: `0x85, 0x01` 을 넣으면 iOS 에서 동작, bluekitchen btstack `hid_keyboard_demo` 도 동일).
- **디스크립터 순서 정리**: Report ID 1 → Modifier(8×1bit) → Reserved(1×8bit) → LED Output(5×1bit + 3×1bit 패딩) → Key1~Key6(6×8bit, Logical Max 0x65 / Usage Max 0x65). iOS 에서 검증된 디스크립터와 같은 순서입니다. 입력 리포트 데이터는 Report ID 를 뺀 8바이트 그대로입니다.
- **L2CAP QoS 표준값 전달**: `registerApp(sdp, inQos=null, outQos=…)` 로 `BluetoothHidDeviceAppQosSettings(SERVICE_BEST_EFFORT, tokenRate=800, tokenBucketSize=9, peakBandwidth=0, latency=11250, delayVariation=MAX)` 을 넘깁니다(AOSP CtsVerifier·macOS/iOS 동작 사례 `hid-barcode-scanner` 와 같은 값).
- **SDP subclass 확인**: `SUBCLASS1_KEYBOARD`(0x40) 유지 — 키보드 단일 컬렉션 디스크립터에는 COMBO(0xC0)가 아닌 KEYBOARD 가 맞습니다. 앱 등록 로그에 `subclass=0x40(SUBCLASS1_KEYBOARD)`, 디스크립터 길이, Report ID, inQos/outQos 요약을 남깁니다.
  - 참고: 맥북/아이폰 Bluetooth 목록에서 이 폰이 **휴대폰 종류(아이콘)** 로 보이는 것은 Android 의 Bluetooth Class of Device 가 `Phone/Smartphone`(AOSP 기본 `0x5A020C`)로 고정되어 있고 앱이 바꿀 공개 API 가 없기 때문입니다. HID 키보드 연결 자체는 SDP 레코드로 이뤄지므로 그 표시만으로 차단되지는 않습니다.
- **HID 제어 콜백 처리·진단 로그 강화**:
  - `onGetReport`: INPUT(id=1 또는 0) → 요청 `bufSize`(최소 8바이트)만큼 0으로 `replyReport`, OUTPUT(id=1 또는 0) → 1바이트 `replyReport`, 그 밖의 Report ID → `reportError(INVALID_RPT_ID)`, 지원하지 않는 type → `reportError(UNSUPPORTED_REQ)`. 요청·응답을 매번 로그에 남깁니다.
  - `onSetReport`: 요청의 type/id/len/data(앞 16바이트 16진수)를 로그로 남기고 `reportError(SUCCESS)` 로 응답합니다.
  - `onSetProtocol`: `프로토콜 모드: Report (protocol=1, device=…)` 처럼 숫자값·기기명까지 로그에 남깁니다. SET_PROTOCOL 응답(HANDSHAKE SUCCESS)은 AOSP HID Device 스택(`hidd_conn.cc`)이 자동으로 보내며, `reportError()` 는 SET_REPORT 응답 전용(Android 문서)이므로 여기서 호출하지 않습니다.
  - `onInterruptData`: 호스트가 LED 등 Output 리포트를 보내면 reportId/len/data 를 로그로 남깁니다.
- **단위 테스트**: `HidKeyMapTest` 에 Report ID 1 (`0x85, 0x01`) 포함·Report ID 항목 1개·LED Output 위치·Logical/Usage Max 0x65·subclass 0x40·QoS 표준값 검증을 추가했습니다(총 20개 테스트).
- **버전**: versionName `0.2.4` / versionCode `6`.

**업그레이드 후 새 디스크립터로 다시 페어링해야 합니다** — 호스트가 기존 페어링의 디스크립터를 캐시하므로 **맥북/아이폰에서 기존 `MacBLE Keyboard` 기기를 삭제(잊기) → 폰에서 HID 시작 먼저 ON → 맥북/아이폰에서 새로 페어링** 순서로 하세요.

## v0.2.3 변경 사항 (이전 버전)

- **긴급 크래시 수정 — `IllegalArgumentException: Profile not supported: 19`**:
  연결이 끊긴 순간 `disconnectDiagnostics()` 가 `BluetoothManager.getConnectionState(device, BluetoothProfile.HID_DEVICE)` 를
  호출했는데, Android 공개 API 의 `BluetoothManager.getConnectionState()` / `getConnectedDevices()` /
  `getDevicesMatchingConnectionStates()` 는 **GATT(7) / GATT_SERVER(8) 만 지원**합니다. `HID_DEVICE(19)` 를 넘기면
  `IllegalArgumentException: Profile not supported: 19` 가 나고, 코드가 `SecurityException` 만 잡고 있어 앱이 즉시 죽었습니다.
  - 이제 HID 연결 상태는 **`BluetoothHidDevice` 프록시의 `proxy.getConnectionState(device)`** 로 읽고,
    `SecurityException` / `IllegalArgumentException` / `Exception` 을 모두 잡아 상태를 `?` 로 남깁니다(진단 로그의 `hidProfileState=`).
  - 저장소 전체에서 `BluetoothManager` 의 `getConnectionState` / `getConnectedDevices` / `getDevicesMatchingConnectionStates` 호출은 이 한 곳뿐이었고, 모두 제거했습니다.
- **수동 전송 단축키 버튼 줄바꿈 수정**: `Cmd+Space` 버튼이 `Cmd+Spac / e` 로 두 줄이 되던 것을 가로 패딩 축소 + `maxLines = 1`, `softWrap = false` 로 한 줄에 들어가게 했습니다.
- **버전**: versionName `0.2.3` / versionCode `5`.

## v0.2.2 변경 사항 (이전 버전)

- **전역 크래시 캡처**: `Application.onCreate` 에서 `Thread.setDefaultUncaughtExceptionHandler` 를 설치합니다.
  잡지 못한 예외가 앱을 죽이면 **크래시 스택(전체 printStackTrace) + 그 시점까지의 로그 300줄 + 기본 상황(앱 버전·기기 모델·Android 버전·시간)** 을
  `macble-crash.txt` 한 파일로 저장한 뒤 기존 핸들러를 호출합니다(앱이 죽는 동작은 그대로, 이전 핸들러도 그대로 호출).
  - 저장 위치 1순위: **`/sdcard/Download/macble-crash.txt`** (Android 10+ 에서는 MediaStore.Downloads 로 권한 없이 저장).
  - 권한이 없거나 실패하면 fallback: 앱 내부 `filesDir/macble-crash.txt` → `getExternalFilesDir(null)/macble-crash.txt`.
  - 항상 최신 크래시 **1개 파일만** 유지(기존 파일을 지우고 새로 씀).
- **앱 화면의 「마지막 크래시 로그」 카드**: 앱을 다시 열면 크래시 파일이 있을 때만 상단에 카드가 나타납니다.
  등록 일시·예외 첫 줄(원인)·파일 경로를 보여 주고, **스택 펼치기/접기** 와 **지우기** 버튼이 있습니다.
  크래시 파일이 없으면 카드는 숨겨집니다.
- **로그 영속화**: 화면 로그(최근 300줄)를 `filesDir/macble-log.txt` 에 비동기·저빈도(≥500ms 병합)로 저장해,
  앱을 재시작해도 직전 로그가 화면에 복원되고 크래시 리포트에도 마지막 로그가 실립니다.
- **비밀값 가림**: 크래시 파일·로그 파일에 쓰기 전에 Slack 토큰 패턴(`xapp-…`, `xoxb-…`, `Bearer …`, `token=`/`password:`)을 `***` 로 가립니다
  (앱은 원래도 로그에 토큰을 찍지 않는 방침을 그대로 유지).
- **단위 테스트**: `CrashReportTest` — 크래시 리포트 생성·시간/예외 요약 파싱·토큰 가림·로그 줄 포맷/복원·300줄 유지.

### 크래시 로그 확인 방법

1. 앱이 "MacBLE이(가) 계속 중단됨" 으로 죽으면 앱을 다시 열고 화면 맨 위의 **「마지막 크래시 로그」** 카드에서
   **스택 펼치기** 를 누릅니다. 확인 후 **지우기** 로 파일을 지울 수 있습니다.
2. PC 에서 adb 로 직접 읽기:
   ```bash
   adb shell cat /sdcard/Download/macble-crash.txt
   # Download 에 저장되지 않은 경우:
   adb shell run-as com.hoonyplus.macble cat files/macble-crash.txt
   adb shell run-as com.hoonyplus.macble ls files external_files
   ```
3. 직전 로그만 보려면: `adb shell cat /sdcard/Download/macble-crash.txt` 의 `===== recent log (last 300) =====` 아래 또는
   `adb shell run-as com.hoonyplus.macble cat files/macble-log.txt`.

## v0.2.1 변경 사항 (이전 버전)

- **연결 버튼**: HID 등록이 끝나면 폰에 페어링(본딩)된 기기 목록이 나오고, 기기의 **연결** 을 누르면
  폰에서 `BluetoothHidDevice.connect(device)` 를 호출합니다(결과를 로그·상태에 표시). **연결 해제** 버튼도 추가.
- **자동 재연결**: HID 가 켜져 있고 연결했던 기기가 `STATE_DISCONNECTED` / `onVirtualCableUnplug` 로 끊기면
  4초 간격으로 최대 10회 `connect()` 를 다시 겁니다(화면에 `자동 재연결: n/10회` 표시). HID 중지·수동 해제 시 멈춥니다.
- **화면 켜짐 유지**: HID 나 Slack 이 켜져 있는 동안 `FLAG_KEEP_SCREEN_ON` 을 적용하는 토글(기본 ON).
- **진단 로그**: `onConnectionStateChanged` 를 `연결 중 / 연결됨 / 해제 중 / 해제됨` 으로 로그에 남기고,
  해제 순간의 진단(본딩 상태·기기 타입·어댑터/HID 프로필 상태·유지 시간·해제 경로)을 한 줄로 기록합니다.
- **블루투스 이름**: 앱에서 폰 전체의 블루투스 이름을 바꿉니다(기본 `MacBLE Keyboard`, 첫 실행 때 한 번 자동 설정).
  `BluetoothAdapter.setName()` 을 호출하며, 맥북 Bluetooth 목록에 이 이름으로 보입니다.
- **고정 서명 키**: v0.2.1 릴리스 APK 는 고정 서명 키로 서명되어, v0.2.1 부터는 같은 서명의 다음 버전을
  `adb install -r` 로 덮어쓰기 업데이트할 수 있습니다.

## APK 다운로드 (폰 브라우저에서 열기)

- **항상 최신 빌드 (고정 파일명)**:
  <https://github.com/hoonyplus/mac-android-bluetooth/releases/latest/download/macble-debug.apk>
- **v0.2.4 debug APK**: <https://github.com/hoonyplus/mac-android-bluetooth/releases/download/v0.2.4/macble-debug.apk>
  (버전 이름 자산: <https://github.com/hoonyplus/mac-android-bluetooth/releases/download/v0.2.4/macble-v0.2.4-debug.apk>)
  - 기존에 저장해 둔 v0.2.0 링크(<https://github.com/hoonyplus/mac-android-bluetooth/releases/download/v0.2.0/macble-v0.2.0-debug.apk>)로 받아도 같은 v0.2.4 파일이 내려옵니다.
- 릴리스 목록: <https://github.com/hoonyplus/mac-android-bluetooth/releases>
- v0.1.0 (Android 8 BLE GATT 레거시): <https://github.com/hoonyplus/mac-android-bluetooth/releases/tag/v0.1.0>

### 폰에 설치하기

1. 안드로이드 폰의 브라우저(Chrome 등)에서 위 APK 링크를 엽니다.
2. 내려받은 `macble-debug.apk` 를 누릅니다.
3. "출처를 알 수 없는 앱 설치" 안내가 나오면 브라우저에게 설치 권한을 허용합니다.
   (Play 프로텍트 경고가 뜨면 "설치" 선택)
4. 앱 서랍에서 **MacBLE** 을 엽니다.
5. **v0.2.0 에서 올라오는 경우**: v0.2.0 은 임시 디버그 키로 서명돼 있어 v0.2.1(고정 키 서명)과 서명이 다릅니다.
   이번 한 번은 기존 앱을 제거한 뒤 설치해야 하며, Slack 토큰 등은 아래처럼 adb 로 백업·복원합니다.
   v0.2.1 부터는 같은 키로 서명하므로 다음 버전부터 `adb install -r` 덮어쓰기가 됩니다.

   ```bash
   # 1) 제거 전: 앱 내부 SharedPreferences 백업 (토큰이 들어 있으니 화면·채팅에 출력하지 마세요)
   adb exec-out run-as com.hoonyplus.macble cat shared_prefs/macble_prefs.xml > macble_prefs.xml

   # 2) 제거 후 고정 서명 APK 설치
   adb uninstall com.hoonyplus.macble
   adb install macble-debug.apk

   # 3) 복원 (run-as 는 디버그 빌드에서만 동작) — 앱을 열기 전에 실행
   adb push macble_prefs.xml /data/local/tmp/macble_prefs.xml
   adb shell "run-as com.hoonyplus.macble sh -c 'mkdir -p shared_prefs && cp /data/local/tmp/macble_prefs.xml shared_prefs/macble_prefs.xml'"
   adb shell rm /data/local/tmp/macble_prefs.xml
   ```

   저장 파일: `/data/data/com.hoonyplus.macble/shared_prefs/macble_prefs.xml`
   (키: `slack_app_token`, `slack_bot_token`, `slack_channel_id`, `slack_auto_enter`, `keep_screen_on`, `bluetooth_name`)

## 사용 순서

### 1) HID 키보드 시작 → 맥북 페어링 → 폰에서 연결

0. **v0.2.4 부터(새 디스크립터)**: 맥북과 아이폰에서 기존 `MacBLE Keyboard` 페어링을 **삭제(기기 잊기)** 한 뒤 아래 순서로 다시 페어링하세요.
   반드시 **폰에서 `HID 시작` 을 먼저 ON**(상태 `등록됨 — 연결 대기`) 으로 만든 다음 맥북/아이폰에서 새로 페어링합니다.
1. 폰에서 MacBLE 앱을 열고 **HID 시작** 을 누릅니다.
   - 상태가 `등록됨 — 연결 대기` 가 되면 폰이 블루투스 HID 키보드로 등록된 것입니다.
2. **폰 검색 가능하게** 를 누릅니다(300초 동안 폰이 검색됩니다).
3. 맥북/아이폰: **시스템 설정 → Bluetooth** 에서 이 폰을 선택해 페어링합니다.
   - 처음 한 번은 폰 화면에 페어링 요청 창이 뜰 수 있습니다 → 허용/페어링.
4. 앱의 **페어링된 기기 (폰에 본딩됨)** 목록에서 MacBook을 찾아 **연결** 을 누릅니다.
   - 폰에서 `BluetoothHidDevice.connect(device)` 를 호출하고 결과를 로그에 남깁니다(`connect(...) → true/false`).
   - 맥북에서 건 연결이 잠깐 `연결됨` 이 되었다가 바로 끊기는 경우, 이 버튼으로 폰에서 연결하면 유지되는 경우가 많습니다.
   - 목록이 비어 있으면 **새로고침** 을 누릅니다.
5. 앱 상태가 `HID 등록: 등록됨 — 연결됨`, `연결된 MacBook: <기기명>` 이 되면 준비 완료입니다.
6. 연결이 끊기면 4초 간격으로 최대 10회 자동 재연결합니다(화면에 `자동 재연결: n/10회 시도 중` 표시).
   - 직접 끊으려면 **연결 해제**, 자동 재연결까지 멈추려면 **HID 중지**.
7. 맥북에서 텍스트 편집기를 열어 두고 앱의 **수동 전송 테스트** 로 확인합니다.
   - 텍스트 입력 + **Send** / **Send + Enter**
   - **Enter** / **Backspace** / **Esc**
   - 단축키 테스트: **Cmd+K**, **Cmd+Space**, **Ctrl+C**

> **한글 주의**: USB HID 키보드는 하드웨어 키 위치(US 배열 스캔코드)만 보냅니다.
> 맥북 입력 소스를 **영문(ABC)** 으로 둔 상태에서 영문·숫자·기호·명령어가 전송됩니다.
> 한글 등 US 배열에 없는 문자는 전송하지 않고 로그에 건너뛴 개수를 표시합니다.
> (두벌식 매핑은 `HidKeyMap.kt` 에 별도로 추가할 수 있게 분리해 두었습니다.)

### 2) 블루투스 이름 — 맥북 목록에 키보드처럼 보이게

- 앱의 **블루투스 이름 (맥북 목록에 보이는 이름)** 입력칸(기본값 `MacBLE Keyboard`)에 이름을 넣고 **이름 저장** 을 누릅니다.
  - `BluetoothAdapter.setName(name)` 이 호출되고 결과(`true/false`, SecurityException)를 로그와 상태 줄에 표시합니다.
  - **폰 전체의 블루투스 기기 이름이 바뀝니다.** (다른 기기와의 블루투스 이름도 함께 바뀜)
  - 이름은 UTF-8 최대 248바이트까지입니다. HID SDP 레코드 이름은 같은 값을 50바이트로 잘라 등록합니다.
- 앱 첫 실행(저장된 이름이 없을 때)에는 `MacBLE Keyboard` 로 한 번 자동 설정합니다.
- 맥북에 이미 페어링해 둔 기록이 있으면, 이름을 바꾼 뒤 맥북 Bluetooth 목록에서 기존 기기를 지우고 다시 페어링해야 새 이름이 반영됩니다.

### 3) 화면 켜짐 유지

- HID 나 Slack 이 켜져 있는 동안 앱 화면이 꺼지지 않도록 `FLAG_KEEP_SCREEN_ON` 을 적용합니다(토글, 기본 ON).
- 꺼 두어도 포그라운드 서비스의 수신·HID 등록은 그대로 동작합니다.

### 4) Slack Socket Mode 수신 (선택)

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

- `BluetoothProfile.HID_DEVICE` 프록시 획득 → `registerApp(sdp, inQos=null, outQos=표준값, …)` →
  호스트 연결 콜백(`onConnectionStateChanged`) 또는 폰의 `connect(bondedDevice)` → `sendReport(device, 1, 8바이트)` (Report ID 1)
- 표준 USB HID 부트 키보드 리포트 디스크립터 등록 (Report ID 1 `0x85,0x01`, 입력 8바이트: Modifier, Reserved, Key1~Key6, LED 출력 1바이트)
- Subclass: `SUBCLASS1_KEYBOARD`, SDP 이름: 기본 `MacBLE Keyboard` (앱에서 바꾼 블루투스 이름을 50바이트로 잘라 사용)
- **페어링된 기기 연결** (v0.2.1): `adapter.bondedDevices` 목록 → `connect(device)` / `disconnect(device)`
  - `SecurityException`, `connect()` 의 `false` 반환을 모두 처리해 로그·상태에 표시
- **자동 재연결** (v0.2.1): `STATE_DISCONNECTED` / `onVirtualCableUnplug` 이벤트에서 마지막으로 연결(또는 연결 시도)했던 기기로
  4초(`RECONNECT_DELAY_MS`) 간격 최대 10회(`RECONNECT_MAX_ATTEMPTS`) `connect()` 재시도. `STATE_CONNECTED` 를 받거나
  HID 중지·수동 해제하면 멈춥니다. 현재 시도 횟수를 `HidUiState.reconnectAttempt` 로 화면에 표시.
- **연결 진단 로그** (v0.2.1): `onConnectionStateChanged` 의 `연결 중 / 연결됨 / 해제 중 / 해제됨` 을 로그에 기록.
  해제 시 해제 경로(`onConnectionStateChanged` vs `onVirtualCableUnplug`), 본딩 상태, 기기 타입, 어댑터 상태,
  HID 프로필 상태, 연결 유지 시간을 한 줄로 남깁니다.
  Android 11 의 공개 API 는 스택의 해제 사유 코드를 주지 않으므로, 사유 코드가 필요하면
  `adb logcat -d | grep -iE "bta_hd|BluetoothHidDevice"` 로 스택 로그를 확인하세요.
- **블루투스 이름** (v0.2.1): `BluetoothAdapter.setName(name)` — 최대 248바이트(UTF-8), Bluetooth 가 `STATE_ON` 이어야 성공.
  앱 첫 실행(저장값 없음) 때 `MacBLE Keyboard` 로 한 번 자동 설정합니다.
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

- Android 12 (API 31) 이상: `BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN` 런타임 요청 (`setName`·`getName`·`connect`·`disconnect`·`bondedDevices` 에 필요)
- Android 13 (API 33) 이상: `POST_NOTIFICATIONS` 런타임 요청
- Android 11 (API 30) 이하: `BLUETOOTH`, `BLUETOOTH_ADMIN` (설치 시 부여, 런타임 요청 없음)
- `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `INTERNET`

## 서명과 업데이트

- 릴리스 자산 이름
  - `macble-debug.apk` — 고정 파일명. `https://github.com/hoonyplus/mac-android-bluetooth/releases/latest/download/macble-debug.apk` 가 항상 최신 릴리스를 가리킵니다.
  - `macble-v<버전>-debug.apk` — 버전 이름 자산.
- v0.2.1 부터 릴리스 APK 는 **저장소 밖에 보관한 고정 서명 키**(RSA 2048, alias `macble`, 10000일 유효)로 재서명해서 올립니다.
  키스토어와 암호는 이 저장소에 없습니다. 같은 인증서로 서명되므로 다음 버전부터는 `adb install -r` 로 덮어쓰기 업데이트가 됩니다.
- v0.2.1 서명자 인증서 SHA-256:
  `E6:C8:35:9A:63:30:B0:93:CC:EF:8A:ED:A5:A7:96:47:51:A4:B7:CF:22:C4:33:FB:BF:74:CC:82:5A:CF:80:14`
- v0.2.0 은 임시 디버그 키 서명이라 v0.2.1 로 올릴 때 한 번은 기존 앱 제거 후 설치해야 합니다(위 "폰에 설치하기" 5번).

## 빌드 (GitHub Actions)

워크플로: `.github/workflows/build.yml`

- `main` push: debug APK 빌드 → 워크플로 artifact 업로드(릴리스 없음)
- `v*` 태그 push: 빌드 후 **GitHub Release** 생성 + `macble-<태그>-debug.apk` 자산 첨부
- 수동 실행(`workflow_dispatch`)의 `release_tag` 입력으로도 릴리스 생성 가능
- 고정 서명: CI 가 만든 APK 를 내려받아 고정 키스토어로 `apksigner sign` 재서명한 뒤
  `gh release upload --clobber` 로 `macble-debug.apk`(고정 이름)과 `macble-<태그>-debug.apk` 를 덮어씁니다.

```bash
git tag v0.2.4
git push origin v0.2.4
```

로컬 빌드(JDK 17 + Android SDK platform 34):

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
# 결과: app/build/outputs/apk/debug/app-debug.apk
```

- minSdk 28 (Android 9) / compileSdk·targetSdk 34
- Kotlin 2.0.20, AGP 8.5.2, Gradle 8.7, Jetpack Compose, OkHttp 4.12.0
- versionName `0.2.4` / versionCode `6`

## 폴더 구조

```
app/src/main/java/com/hoonyplus/macble/
  MainActivity.kt          화면(Compose): 상태, 페어링된 기기 연결/해제, 블루투스 이름, 화면 켜짐 유지, 수동 테스트, Slack 설정, 로그
  MacBleApp.kt             Application + AppContainer (HID/Slack/설정/로그 공유)
  HidKeyboardManager.kt    BluetoothHidDevice 등록·연결(connect/disconnect/자동 재연결)·진단 로그·블루투스 이름
  HidKeyMap.kt             US 배열 HID 키 매핑, 단축키 파서, 리포트 생성
  SlackSocketManager.kt    apps.connections.open + WebSocket + 이벤트 처리
  MacBleService.kt         Foreground Service (connectedDevice)
  AppPrefs.kt              설정 저장 (SharedPreferences `macble_prefs`: Slack 설정, 화면 켜짐 유지, 블루투스 이름)
  LogStore.kt              화면 로그 (최근 300줄) + 파일 영속화(재시작 시 복원)
  LogFilePersistence.kt    최근 로그 300줄을 filesDir/macble-log.txt 에 비동기·저빈도 저장
  CrashReport.kt           크래시 리포트 텍스트 생성·파싱·비밀값 가림 (JVM 단위 테스트 대상)
  CrashHandler.kt          전역 크래시 핸들러 + 크래시 파일 저장/조회/삭제 (Download/MediaStore/내부 저장소)
app/src/test/java/com/hoonyplus/macble/HidKeyMapTest.kt  키 매핑 단위 테스트
app/src/test/java/com/hoonyplus/macble/CrashReportTest.kt  크래시 리포트·로그 영속화 단위 테스트
legacy/mac_server.py       (레거시) Android 8 BLE GATT 서버 — 지금은 불필요
s7-lineageos/              (참고) Galaxy S7 LineageOS 설치 도우미 (Windows)
.github/workflows/build.yml
```

## 문제 해결

- **v0.2.3 이하에서 맥북/아이폰이 `연결됨 → 프로토콜 모드: Report → 즉시 해제됨`**: v0.2.4 에서 Report ID 1·QoS·디스크립터 순서를 고쳤습니다(위 v0.2.4 변경 사항).
  설치 후 **맥북/아이폰에서 기존 기기를 삭제 → 폰에서 HID 시작 먼저 ON → 새로 페어링** 하세요. 새 페어링 없이는 호스트가 옛 디스크립터를 계속 씁니다.
- **맥북/아이폰 Bluetooth 목록에 휴대폰 아이콘·종류로 표시됨**: Android 의 Class of Device 가 `Phone/Smartphone`(0x5A020C)로 고정되어 앱이 바꿀 수 없기 때문입니다(휴대폰 제조사/OS 값). HID 키보드 연결은 SDP 레코드로 이뤄지므로 이 표시 자체가 차단 사유는 아닙니다.
- **v0.2.2 에서 연결이 끊길 때마다 `Profile not supported: 19` 크래시**: v0.2.3 에서 고쳤습니다(위 v0.2.3 변경 사항).
  이제 해제 진단 줄의 `hidProfileState=` 는 HID 프록시에서 읽은 상태 값(`0`=해제됨, `2`=연결됨 등)을 남깁니다.
- **앱이 "MacBLE이(가) 계속 중단됨" 으로 죽음**: 앱을 다시 열어 맨 위의 **「마지막 크래시 로그」** 카드를 펼치거나,
  PC 에서 `adb shell cat /sdcard/Download/macble-crash.txt` 로 스택과 직전 로그를 확인하세요.
  파일이 Download 에 없으면 앱 내부 저장소에 있습니다: `adb shell run-as com.hoonyplus.macble cat files/macble-crash.txt`.
  카드는 크래시 파일이 있을 때만 보이며 **지우기** 로 지울 수 있습니다.

- **맥북에서 "연결"을 눌렀더니 잠깐 `연결됨`/`연결 중` 이 보였다가 바로 `연결 안 됨` 으로 돌아감**:
  맥북(호스트)이 건 연결을 폰이 받는 이벤트(`onConnectionStateChanged`)는 도달하지만 몇 초 안에 해제되는 경우입니다.
  앱의 **페어링된 기기** 목록에서 그 MacBook의 **연결** 을 탭해 폰 쪽에서 `connect()` 를 걸어 보세요.
  그래도 끊기면 한 번 더 재시도(자동 재연결 최대 10회)되고, 로그의 `해제 진단[...]` 줄에 본딩 상태·유지 시간이 남습니다.
  스택의 정확한 사유 코드는 공개 API 에 없으므로 필요하면 맥북에서 `adb logcat -d | grep -iE "bta_hd|BluetoothHidDevice"` 로 확인하세요.
- **`HID 앱 등록 요청이 거부되었습니다`**: 블루투스가 켜져 있는지 확인 후 다시 **HID 시작**.
  앱 권한(블루투스)을 거부했다면 시스템 설정 → 앱 → MacBLE → 권한에서 허용하세요.
- **맥북 블루투스 목록에 폰이 안 보임**: **폰 검색 가능하게** 를 누른 뒤 300초 안에 맥북에서 검색하세요.
  이미 예전에 페어링한 기록이 있으면 맥북/폰 양쪽에서 기존 페어링을 지우고 다시 연결하세요.
- **맥북 목록에 `Samsung Galaxy S7` 로만 보임**: 앱의 **블루투스 이름** 에서 `MacBLE Keyboard` 로 저장한 뒤,
  맥북에서 기존 기기를 지우고 다시 페어링하세요. 첫 실행 때는 자동으로 한 번 설정됩니다.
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
