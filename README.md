# mac-android-bluetooth (MacBLE) v0.3.3

안드로이드 폰(Galaxy S7, LineageOS 18.1 / Android 11)을 **블루투스 HID 키보드**로 만들어
맥북·아이폰에 키 입력을 보내고, **Slack Socket Mode**로 특정 채널의 새 메시지를 받아 자동으로 타이핑하는 앱입니다.

- 💻 **맥북 쪽 단축키 스크립트** — ⌃⌥E 클로드 로그→슬랙 전송, ⌃⌥T Teams 웹훅 전송, ⌃⌥Z `claude --continue` 재개: [mac/README.md](mac/README.md)
- **맥북에는 아무것도 설치하지 않습니다.** (v0.1.0 의 BLE GATT 서버 `mac_server.py` 는 [legacy/](legacy/README.md) 로 이동)
- **v0.3.3 — 날짜·시간대별 접힘형 로그 뷰어 · 날짜별 파일 저장**: 300줄 평면 로그 목록을 **접힘형 계층 아코디언**으로 바꿨습니다. **오늘 로그**는 기본 접힘이고 펼치면 **시간대별(`22시 (N건)`, `21시 (N건)`, … 최신 시간대 우선)** 아코디언(로그가 없는 시간대는 숨김)만 보이다가 클릭한 시간대만 펼쳐집니다. **과거 로그 조회**도 기본 접힘이고 펼치면 **월별(`2026-12`) → 날짜별(`2026-12-27`, … 최신 우선) → 시간대별** 아코디언입니다. 저장은 **날짜별 파일(`logs/YYYY-MM-DD.log`)** 로 나눠 최근 **30일**만 보관(초과 자동 삭제), 하루 최대 **2,000줄** 안전 캡, 기존 `macble-log.txt` 는 자동 마이그레이션됩니다. `복사` / `오늘 지우기` / `이 날 지우기` / `전체 지우기` 버튼 포함. 아래 "v0.3.3 변경 사항" 참고.
- **v0.3.2 — GATT GAP 서비스(`0x1800`) + Appearance(`0x2A01` = `0x03C1` Keyboard) 노출 시도**: 맥북 Bluetooth 설정에서 S7 이 `기기 유형: 휴대전화`로 보이는 문제를 줄이기 위해, BLE GATT 서버에 표준 **GAP Service(`0x1800`)** 와 **Appearance(`0x2A01`, little-endian `C1 03` = Keyboard)**, **Device Name(`0x2A00`, `"MacBLE Keyboard"`)** 를 추가했습니다. Android 11 스택이 `0x1800` 을 거부·무시해도 **BLE HID(`0x1812`) 등록·광고·기존 동작은 그대로**이며, 앱 로그에 GAP 등록 결과가 남습니다. 키 입력 명령(`!log`·`!teams`·`!cont`·`!wake`·`!unlock`)·암호화 저장·Slack 필터는 변경 없습니다. 아래 "v0.3.2 변경 사항" 참고.
- **v0.3.1 — `!teams`(⌃⌥T) 추가**: Slack 에서 **`!teams`**(앞뒤 공백 허용·대소문자 무시)를 보내면 **⌃⌥T (`CTRL+ALT+T`)** 단축키를 보내 맥북의 Teams 웹훅 로그 전송 스크립트(`mac/send-claude-log-teams.sh`)를 실행합니다. `!log`(⌃⌥E)·`!cont`(⌃⌥Z)·`!wake`(Left Shift 단독)·`!unlock` 은 그대로입니다. 아래 "v0.3.1 변경 사항" 참고.
- **v0.3.0 — `!unlock`(기기 암호화 저장 맥북 잠금해제) · 앱 UI 암호 설정**: 메인 화면 **"맥북 잠금해제 암호"** 섹션에서 맥북 잠금해제 암호를 입력해 **Android Keystore(AES-256/GCM)로 기기에만 암호화 저장**하고, Slack 에서 **`!unlock`**(앞뒤 공백 허용·대소문자 무시)을 보내면 **Left Shift → 1500ms 대기 → ASCII 직접 매핑으로 암호 → Enter** 순서로 잠금을 풉니다. `!log`(⌃⌥E)·`!wake`(Left Shift 단독)는 v0.2.9 그대로입니다. 아래 "v0.3.0 변경 사항" 참고.
- **v0.2.9 — `!wake` 추가 · `!log` 단축키 ⌃⌥E 원복**: `!wake`(앞뒤 공백 허용·대소문자 무시)를 받으면 **Left Shift 단독 1회 press→release** 만 보내 문자·Enter 입력 없이 macOS 화면 보호기 idle 타이머만 리셋합니다. v0.2.8 에서 ⌃⇧E 로 바뀌었던 `!log` 는 맥북 Shortcuts 단축어 키에 맞춰 **⌃⌥E**(Ctrl+Option+E) 로 되돌렸습니다(`!cont` → ⌃⌥Z 그대로). 아래 "v0.2.9 변경 사항" 참고.
- **v0.2.8 — (이전 버전) `!log` 단축키를 ⌃⇧E(Ctrl+Shift+E)로 변경**했다가 v0.2.9 에서 ⌃⌥E 로 원복했습니다.
- **v0.2.7 — 한/영 입력 소스 자동 전환(Ctrl+Space)**: 한글/영문이 섞인 메시지를 글자 종류별 구간으로 나눠 구간이 바뀔 때마다 macOS 입력 소스를 자동 전환합니다. 아래 "v0.2.7 변경 사항" 참고.
- **v0.2.6 — Slack 에코 방지 · 우리 봇 메시지 입력 · 한글 두벌식 · 단축키 명령(`!log` / `!cont`)**: 아래 "v0.2.6 변경 사항" 참고.
- **v0.2.5 부터 HID 모드를 화면에서 고릅니다(기본값 `BLE HID`)**:
  - `BLE HID` = **HID over GATT (HoG)** — `BluetoothGattServer`(peripheral) + `BluetoothLeAdvertiser` 로 HID Service(`0x1812`)를 광고해 Classic Bluetooth 를 완전히 우회합니다. macOS·iOS 호환을 노립니다.
  - `Classic HID` = 기존 `BluetoothHidDevice`(Classic BT) 방식.
- Slack 수신은 앱을 켜 둔 동안(포그라운드 서비스) 화면이 꺼져도 유지됩니다.

## v0.3.3 변경 사항 — 날짜·시간대별 접힘형 로그 뷰어 · 날짜별 파일 저장

배경: 매5 메인 화면 로그가 300줄짜리 평면 목록이라 화면이 로그로 길어지고, 지난 날 로그를 날짜·시간대로 골라 볼 수 없었습니다. v0.3.3 은 로그를 **접힘형 계층 아코디언**(오늘 로그 → 시간대 → 로그, 과거 로그 조회 → 월 → 날짜 → 시간대)으로 바꾸고, 저장도 **날짜별 파일**(`logs/YYYY-MM-DD.log`)로 나눴습니다.

- **오늘 로그 (`오늘 로그 (N건)`)** — 기본 **모두 접힘**. 펼치면 **시간대별**(`22시 (N건)`, `21시 (N건)`, … 최신 시간대 우선) 아코디언만 보이고, 클릭한 시간대의 로그만 펼쳐집니다. 로그가 없는 시간대는 표시하지 않습니다. `복사`(오늘 로그 전체를 클립보드로) / `오늘 지우기`.
- **과거 로그 조회 (`과거 로그 조회 (N일)`)** — 기본 접힘. 펼치면 **월별(`2026-12`) → 날짜별(`2026-12-27`, `2026-12-26`, … 최신 우선) → 시간대별(`21시 (N건)`, … 최신 우선)** 아코디언. 날짜 로그는 펼칠 때 파일에서 읽습니다(메모리에는 오늘 로그만 둠). 날짜별 `복사` / `이 날 지우기`, 과거 전체 `전체 지우기`.
- **날짜별 파일 저장 (`LogFilePersistence`, `LogStore`)** — `filesDir/logs/YYYY-MM-DD.log`(UTF-8) 하루 한 파일.
  - 새 로그 라인은 `[YYYY-MM-DD HH:mm:ss] source: text` 형식.
  - 최근 **30일**만 보관하고 30일이 지난 날짜 파일은 자동으로 지웁니다(오늘 포함 30일 — 오늘-29일 파일까지 보관, 오늘-30일부터 삭제).
  - 하루 최대 **2,000줄** 안전 캡 — 넘으면 오래된 줄부터 버립니다.
  - 자정이 지나 새 로그가 들어오면 오늘 목록은 새 날짜로 넘어가고 어제 로그는 `과거 로그 조회`의 어제 날짜로 옮겨집니다.
  - **구형 단일 파일 마이그레이션**: 기존 `filesDir/macble-log.txt`(`[HH:mm:ss] source: text`)는 첫 접근 때 오늘 날짜 파일로 옮기고(날짜 없는 라인은 오늘 날짜로 복원, 날짜가 있는 라인은 그 날짜 유지) 구형 파일을 지웁니다. `LogStore.parseLine`·`CrashReport` 는 두 형식을 모두 읽습니다.
  - 크래시 리포트(`CrashHandler`)는 날짜별 파일에서 최근 300줄을 읽습니다(구형 파일 폴백 유지).
- **그대로인 것**: `!log`(⌃⌥E)·`!teams`(⌃⌥T)·`!cont`(⌃⌥Z)·`!wake`(Left Shift 단독)·`!unlock`, 한/영 자동 전환, `AndroidKeyStore` 암호화 저장, `allowBackup="false"`, HID/BLE 동작, 고정 서명키·고정 링크.
- **단위 테스트**: `LogDatedStoreTest`(신규) 22건 — 날짜/월/시간대 그룹핑·빈 시간대 숨김, 날짜 라인 포맷/파싱 왕복, 구형 라인 마이그레이션(오늘 날짜 복원·날짜 라인 유지·기존 오늘 파일과 병합), 자정 롤오버, 일당 2,000줄 캡, 30일 보관 정리, 오늘/날짜/전체 지우기, 날짜별 줄 수·과거 읽기, 크래시 스냅샷 300줄 — 기존 포함 **총 104건 통과**.
- **버전**: versionName `0.3.3` / versionCode `15`, 헤더 `MacBLE v0.3.3`.

**S7 설치·확인 순서 (v0.3.3)**: 기존 앱 **덮어쓰기 설치**(같은 고정 서명 — 토큰·설정 유지) → 헤더 `MacBLE v0.3.3` 확인 → **오늘 로그**는 접힌 상태(시간대별 헤더만) → `22시 (N건)` 클릭하면 그 시간대 로그만 펼쳐지는지 확인 → `과거 로그 조회` 펼침 → `2026-12` → `2026-12-27` → `21시` 순으로 클릭해 과거 로그가 보이는지 확인 → `복사` / `오늘 지우기` / `이 날 지우기` / `전체 지우기` 동작 확인.

## v0.3.2 변경 사항 — GATT GAP 서비스(`0x1800`) + Appearance(`0x2A01` = `0x03C1` Keyboard)

배경: 맥북 Bluetooth 설정에서 S7 이 `기기 유형: 휴대전화`로 표시됩니다. Android 공개 API `AdvertiseData.Builder` 로는 광고 패킷에 GAP Appearance 를 넣을 수 없어(v0.2.5), **GATT GAP Service(`0x1800`)** 를 직접 등록해 호스트가 Appearance(`0x2A01`, `0x03C1` = Keyboard)를 읽게 하는 시도입니다.

- **`BleHidDescriptor` (`BleHidKeyboardManager.kt`)**: `SERVICE_GAP = 0x1800`, `CHAR_DEVICE_NAME = 0x2A00`, `CHAR_APPEARANCE = 0x2A01` 및 UUID 추가. 순수 함수 `gapCharacteristicValue(uuid16, deviceName)` — Appearance 요청엔 `[0xC1, 0x03]`(little-endian `0x03C1` Keyboard) 복사본, Device Name 요청엔 UTF-8 `"MacBLE Keyboard"`(15바이트) 또는 설정된 이름, 그 밖의 UUID 는 `null`. `classifyGapRegistration(accepted, status)` 로 GAP 등록 결과(ADDED / REJECTED / FAILED / NO_CALLBACK)를 분류합니다.
- **GAP 서비스 구성 (`buildGapService`)**: `0x1800` Primary, `Device Name (0x2A00, READ)` = UTF-8 이름, `Appearance (0x2A01, READ)` = `C1 03`. 페어링 전에 호스트가 읽으므로 둘 다 비암호화 READ 입니다. 기존 HID(`0x1812`)·Battery(`0x180F`)·Device Information(`0x180A`) 서비스는 그대로이고, GAP 을 **맨 마지막(4번째)** 에 추가합니다.
- **실패해도 HID 는 그대로 (무회귀)**: `0x1800` 은 Android 11 스택이 예약·무시하거나 거부할 수 있어 다음을 모두 처리합니다.
  - `addService()` 반환 `false`/예외 → 재시도 없이 `GAP 서비스(0x1800) 추가 거부(result=false) — GAP 없이 BLE HID(0x1812)만으로 계속 진행` 로그 후 다음 단계.
  - `onServiceAdded` 가 `GATT_SUCCESS(0)` 가 아니면 → 재시도 없이 `GAP 서비스(0x1800) 등록 실패(status=N) — GAP 없이 BLE HID(0x1812)만으로 계속 진행`.
  - `addService()` 가 `true` 를 돌려줬는데 `onServiceAdded` 콜백이 오지 않으면 → 1초(`GAP_ADD_TIMEOUT_MS = 1000`) 타임아웃 워치독 뒤 `GAP 서비스(0x1800) onServiceAdded 응답 없음(타임아웃 1000ms) — GAP 없이 BLE HID(0x1812)만으로 계속 진행`.
  - 성공하면 → `GAP 서비스(0x1800) 등록됨(status=0) — Appearance 0x2A01=[C1 03](Keyboard 0x03C1), Device Name 0x2A00="MacBLE Keyboard" 노출`.
  - 타임아웃 뒤 늦게 콜백이 오면 추가 작업 없이 `GAP 서비스(0x1800) 콜백이 타임아웃 뒤 도착함` 만 로그합니다.
- **GATT read 응답**: `onCharacteristicReadRequest` → `valueForCharacteristic` 이 `0x2A01` 에 `[0xC1, 0x03]`, `0x2A00` 에 UTF-8 이름을 돌려주고, 로그에 `CHAR READ 요청: Appearance(GAP) (0x2A01) … 응답 2바이트 [C1 03]` / `Device Name(GAP) (0x2A00) … 응답 15바이트 [4D 61 63 …]` 처럼 남습니다.
- **그대로인 것**: `!log`(⌃⌥E)·`!teams`(⌃⌥T)·`!cont`(⌃⌥Z)·`!wake`(Left Shift 단독)·`!unlock`, 한/영 자동 전환, `AndroidKeyStore` 암호화 저장, `allowBackup="false"`, `SlackMessageFilter.kt`, HID Report Map·Report Reference·CCCD, 고정 서명키·고정 링크.
- **단위 테스트**: `BleHidDescriptorTest` 에 GAP UUID(`0x1800`/`0x2A00`/`0x2A01`), Appearance read `[0xC1, 0x03]`(little-endian `0x03C1`·복사본 확인), Device Name UTF-8 `"MacBLE Keyboard"`(15바이트·사용자 지정 이름), 비-GAP UUID `null`, GAP 등록 결과 분류(ADDED/REJECTED/FAILED/NO_CALLBACK·타임아웃 1000ms) 5건 추가 — 기존 포함 **총 82건 통과**.
- **버전**: versionName `0.3.2` / versionCode `14`, 헤더 `MacBLE v0.3.2`.

**S7 설치·확인 순서 (v0.3.2)**: 기존 앱 **덮어쓰기 설치**(같은 고정 서명 — 토큰·설정 유지) → 헤더 `MacBLE v0.3.2` 확인 → `BLE HID 시작` → 앱 로그에서 `GATT 서비스 추가 요청: GAP Service(0x1800) … → true/false` 와 그다음 줄들(`GAP 서비스(0x1800) 등록됨` / `등록 실패` / `추가 거부` / `응답 없음(타임아웃)` 중 하나)을 확인합니다. 어느 쪽이든 `GATT 서비스 등록 완료 — BLE 광고를 시작합니다` 가 이어지고 HID(`0x1812`)는 이전과 같이 동작해야 합니다. 맥북 Bluetooth 설정에서 기존 `MacBLE Keyboard` 를 **잊기(삭제)하고 새로 페어링**한 뒤, `기기 유형` 이 Keyboard 로 바뀌었는지 확인합니다. Android 11 스택이 `0x1800` 을 무시하면 기기 유형은 휴대전화로 남을 수 있으며, 그 경우에도 기존 HID 동작에는 영향이 없습니다.

## v0.3.1 변경 사항 — `!teams`(⌃⌥T) 추가 · Teams 웹훅 로그 전송

배경: 맥북 쪽에 Teams 웹훅으로 Claude 로그를 보내는 스크립트(`mac/send-claude-log-teams.sh`, 단축어 ⌃⌥T)가 추가되어, Slack 에서 한 줄 **`!teams`** 로 실행할 수 있게 앱에 단축키 명령을 추가했습니다.

- **`SlackCommands.kt`**: `TEAMS = SlackShortcutCommand("!teams", "CTRL+ALT+T")` 추가 — 앞뒤 공백 허용·대소문자 무시(`!TEAMS`, `!Teams` 등). `all`·`caseInsensitive` 에 포함되어 현재 HID 모드(BLE/Classic)의 `sendShortcut` 으로 ⌃⌥T를 보냅니다. 명령 텍스트는 입력하지 않으며 에코 가드에 걸리지 않습니다.
- **앱 UI (`MainActivity.kt`)**: Slack 안내 문구에 `!teams → ⌃⌥T` 추가. 앱 로그에는 기존과 같은 형식으로 `단축키 명령 !teams → CTRL+ALT+T (BLE HID)` 가 남습니다.
- **그대로인 것**: `!log` → ⌃⌥E, `!cont` → ⌃⌥Z, `!wake` → `SHIFT`, `!unlock` → 저장된 잠금해제 암호(Shift → 1500ms → ASCII 직접 매핑 → Enter), 한/영 자동 전환, 에코 방지, 고정 서명키·고정 링크 — 건드리지 않았습니다.
- **단위 테스트**: `SlackCommandsTest` 에 `!teams` 파싱(대소문자 무시·앞뒤 공백·명령 아닌 메시지) 1건, `!teams` → `CTRL+ALT+T`(HID 리포트 0x05·0x17, 기존 `!log`·`!cont` 와 키가 다름) 1건 추가 — 기존 포함 **총 77건 통과**.
- **버전**: versionName `0.3.1` / versionCode `13`, 헤더 `MacBLE v0.3.1`.

**S7 설치·확인 순서 (v0.3.1)**: 기존 앱 **덮어쓰기 설치**(같은 고정 서명 — 토큰·설정 유지) → 헤더 `MacBLE v0.3.1` 확인 → `BLE HID 시작` → 맥북 Shortcuts 의 Teams 로그 단축어가 **⌃⌥T** 로 등록돼 있는지 확인 → Slack `#claude-remote` 에 `!teams` 를 보내 로그에 `단축키 명령 !teams → CTRL+ALT+T` 가 찍히고 Teams 채널에 `[claude log] …` 카드가 오는지 확인합니다.

## v0.3.0 변경 사항 — `!unlock`(기기 암호화 저장 맥북 잠금해제) · 앱 UI 암호 설정

배경: 사용자 결정 `"기기 안에 패스워드 설정하는 옵션 넣으면 되네"` 에 따라, 맥북 잠금 화면까지 Slack 한 줄(`!unlock`)로 열 수 있게 **맥북 잠금해제 암호를 기기 안에만 암호화 저장**하고 `!unlock` 명령을 추가했습니다. `!log`(⌃⌥E)·`!wake`(Left Shift 단독)는 v0.2.9 그대로입니다.

- **기기 내 암호화 저장 (`UnlockSecretStore.kt` 신규)**: Android Keystore(`AndroidKeyStore`)에 만든 **AES-256 키**로 `AES/GCM/NoPadding` 암호화한 값만 별도 SharedPreferences(`macble_unlock_secure`)에 `[ivLen][IV][암호문+태그]` Base64 로 저장합니다. 키는 Keystore 밖으로 나오지 않습니다. `AndroidManifest.xml` 의 `android:allowBackup="false"` 를 확인·유지해 이 저장소도 기기 백업에서 제외합니다. 암호 원문은 Logcat·앱 로그·화면·Slack·GitHub 어디에도 남기지 않습니다.
- **앱 UI (`MainActivity.kt`)**: 메인 화면에 **"맥북 잠금해제 암호"** 섹션 — 가림 입력 칸(`PasswordVisualTransformation` + `KeyboardType.Password`) + **저장 / 삭제** 버튼 + `설정됨` / `미설정` 표시(원문 미노출). 안내 한 줄: `기기에만 암호화 저장되며 Slack으로 전송되지 않아요. (!unlock은 맥북 영문 입력 상태 기준)`. 저장은 출력 가능한 ASCII(영문·숫자·기호·공백)만 허용하고 한글이 섞이면 거부합니다.
- **Slack 명령 `!unlock`** (앞뒤 공백 허용, 대소문자 무시) — `SlackCommands.UNLOCK`:
  - 미설정이면 **아무 키도 보내지 않고** 앱 로그에 `잠금해제 암호 미설정 (!unlock 무시)` 만 남깁니다.
  - 설정돼 있으면 현재 HID 모드(BLE/Classic)의 `sendUnlockSequence` 로 ① **Left Shift 1회 탭**(화면 보호기 깨우기) → ② **1500ms 대기**(잠금 화면 암호 칸 포커스) → ③ 저장된 암호를 **ASCII 직접 매핑**(`HidKeyMap.asciiDirectStrokes` — US 배열만, 한글 두벌식·`Ctrl+Space` 입력 소스 자동 전환 없음) → ④ **Enter 1회**.
  - `!unlock` 은 텍스트 일반 경로(`sendText`)를 타지 않아 **에코 가드에 기록되지 않고** 입력 소스 상태도 바꾸지 않습니다. 앱 로그에는 `잠금해제 시퀀스 전송(BLE): Shift → 1500ms → N타 → Enter`, 완료 시 `잠금해제 명령 !unlock 실행 (암호 전송 완료, N자)` 처럼 **원문 없이 글자 수만** 남깁니다.
- **`HidKeyMap.kt`**: `supportsAsciiDirect(c)`(US 배열 매핑 가능 문자) · `asciiDirectStrokes(text)`(ASCII 직접 매핑 — 줄바꿈·탭 변환도 하지 않고, 매핑 불가 문자는 건너뛰고 개수만 셈).
- **`UnlockSequence.kt` (신규)**: `UnlockSequence`(Shift·대기 1500ms·암호 스트로크·Enter)와 `UnlockCommand.resolve(storedPassword)` — 미설정(`NotConfigured`) / 보낼 수 없는 문자(`Invalid`) / 보낼 시퀀스(`Send`) 판정과 원문 없는 완료·실패 로그 문구.
- **그대로인 것**: `!log` → ⌃⌥E, `!cont` → ⌃⌥Z, `!wake` → `SHIFT`, 한/영 자동 전환(`Ctrl+Space`), 에코 방지(`SlackEchoGuard`), 우리 봇 필터(`SlackMessageFilter`), 한글 두벌식 매핑, 고정 서명키·고정 링크.
- **단위 테스트**: `SlackCommandsTest` 에 `!unlock` 파싱(대소문자 무시·앞뒤 공백·명령 아닌 메시지) 1건, `HidKeyMapTest` 에 ASCII 직접 매핑 3건, `UnlockSequenceTest`(신규) 5건(미설정 무시, Shift → 1500ms → 타이핑 → Enter 순서, `Ctrl+Space` 미개입, 한글 섞인 암호 거부, 로그 원문 미노출) — 기존 포함 **총 75건 통과**. `mac/` 스크립트 테스트 **53/53 통과**.
- **버전**: versionName `0.3.0` / versionCode `12`, 헤더 `MacBLE v0.3.0`.

**S7 설치·확인 순서 (v0.3.0)**: 기존 앱 **덮어쓰기 설치**(같은 고정 서명 — 토큰·설정 유지) → 헤더 `MacBLE v0.3.0` 확인 → `맥북 잠금해제 암호` 칸에 암호 입력 → `저장` (`설정됨` 표시, 입력 칸 비워짐) → `BLE HID 시작` → 맥북을 잠근 뒤 Slack `#claude-remote` 에 `!unlock` 을 보내면 Shift 로 깨어나 약 1.5초 뒤 암호가 입력되고 Enter 로 잠금이 열리는지 확인합니다(맥북 입력 소스가 영문 ABC 일 때). 암호를 지우려면 같은 섹션의 `삭제` 를 누릅니다.

## v0.2.9 변경 사항 — `!wake` 추가 · `!log` 단축키 ⌃⌥E 원복

배경: v0.2.8 에서 `!log` 를 `⌃⇧E` 로 바꿨지만, 사용자의 맥북 Shortcuts 단축어(`Claude 로그 보내기`)는 `⌃⌥E` 로 유지 중이었습니다. v0.2.9 는 `!log` 를 **`⌃⌥E`(Ctrl+Option+E)** 로 되돌리고, 맥북 화면 보호기 idle 타이머만 리셋하는 **`!wake`** 명령을 추가합니다.

- **`SlackCommands.kt`**: `LOG`(`!log`) 명세를 `"CTRL+SHIFT+E"` → **`"CTRL+ALT+E"`** 로 원복(`!cont` → `"CTRL+ALT+Z"` 그대로). `WAKE`(`!wake`) 명세는 **`"SHIFT"`** — Left Shift(`HidModifier.SHIFT`, 0x02) 단독 press→release 1회이며 키 코드가 0 이라 문자·Enter 가 입력되지 않습니다. `!wake` 는 앞뒤 공백을 허용하고 대소문자를 가리지 않습니다(`!WAKE`, `!Wake` 등). `!log`·`!cont` 는 기존처럼 정확히 일치할 때만 동작합니다.
- **`HidKeyMap.parseShortcut`**: 수정키 이름 하나만(`"SHIFT"` 등) 오면 `KeyStroke(HidModifier.SHIFT, 0)` — 수정키 비트만 있는 8바이트 리포트(`02 00 00 00 00 00 00 00`)를 만들고, 이어서 모두 0 인 release 리포트를 보냅니다. 토큰 소모·터미널 출력·에코 없음.
- **그대로인 것**: `!cont`(⌃⌥Z), 한/영 자동 전환(`Ctrl+Space`), 에코 방지(`SlackEchoGuard`), 우리 봇 메시지 필터(`SlackMessageFilter`), 한글 두벌식 매핑 — 건드리지 않았습니다.
- **맥북 단축어**: `Claude 로그 보내기` 는 **⌃⌥E** (`Ctrl`+`Option`+`E`), `Claude 재개` 는 **⌃⌥Z** 그대로입니다. `mac/README.md`·`mac/install-shortcuts.sh`·`mac/send-claude-log.sh`·skhd 예시(`ctrl + alt - e`)도 ⌃⌥E 로 되돌렸습니다.
- **단위 테스트**: `SlackCommandsTest` 에 `!wake` 파싱(대소문자 무시·공백)·`SHIFT` 단독 리포트·`!log` ⌃⌥E 원복 검증을 추가/수정하고 `HidKeyMapTest` 에 수정키 단독 파싱 확인을 더했습니다 — 기존 포함 **총 66건 통과**. `mac/` 테스트 **53/53 통과**.
- **버전**: versionName `0.2.9` / versionCode `11`, 헤더 `MacBLE v0.2.9`.

**S7 설치·확인 순서 (v0.2.9)**: 기존 앱 **덮어쓰기 설치**(같은 고정 서명 — 토큰·설정 유지) → 헤더 `MacBLE v0.2.9` 확인 → `BLE HID 시작` → Slack `#claude-remote` 에 `!log` 를 보내 로그에 `단축키 명령 !log → CTRL+ALT+E` 가 찍히고 `[claude log] …` 메시지가 돌아오는지 확인 → `!wake` 를 보내 로그에 `단축키 명령 !wake → SHIFT` 만 찍히고 터미널에는 아무것도 입력되지 않으며 맥북 화면 보호기 idle 타이머가 리셋되는지 확인합니다.

## v0.2.8 변경 사항 (이전 버전) — `!log` 단축키 ⌃⇧E (Ctrl+Shift+E)

배경: v0.2.7 까지 앱은 `!log` 를 받으면 **⌃⌥E**(Ctrl+Option+E)를 HID 로 보냈습니다. 그런데 맥북에서 **Termius** 터미널 창에 포커스가 있을 때는 Shortcuts 단축어 글로벌 단축키(⌃⌥E)가 먹지 않았습니다(바탕화면 등 다른 앱에 포커스가 있을 때는 동작 확인). 사용자가 Shortcuts 단축어 키보드 단축키를 **⌃⇧E**(Ctrl+Shift+E)로 바꾸자 잘 동작함을 확인했고(로그 수신 확인), 앞으로 맥 기본 Terminal 에서 Claude Code 를 쓰기로 해서 **단축어 키는 ⌃⇧E 로 둡니다**.

- **`SlackCommands.kt`**: `LOG` (`!log`) 의 명세를 `"CTRL+ALT+E"` → **`"CTRL+SHIFT+E"`** 로 변경 (`!cont` → `"CTRL+ALT+Z"` 그대로). `HidKeyMap.parseShortcut("CTRL+SHIFT+E")` 는 `HidModifier.CTRL or HidModifier.SHIFT`(0x03) + E(0x08) 리포트를 만듭니다. `HidModifier.SHIFT` 는 이미 있던 상수(0x02)를 그대로 씁니다.
- **그대로인 것**: 에코 방지(`SlackEchoGuard`), 우리 봇 메시지 필터(`SlackMessageFilter`), 한글 두벌식 매핑, 한/영 입력 소스 자동 전환(`InputSourcePlan` / Ctrl+Space) — 바꾸지 않았습니다. 단축키 명령은 여전히 텍스트를 타이핑하지 않고 현재 HID 모드의 `sendShortcut` 으로 보냅니다.
- **맥북 단축어 설정**: Shortcuts 앱 → `Claude 로그 보내기` 단축어 → `ⓘ` → `Add Keyboard Shortcut` → **⌃⇧E** (`Ctrl`+`Shift`+`E`). `mac/README.md`·`mac/install-shortcuts.sh`·skhd 예시(`ctrl + shift - e`)도 ⌃⇧E 기준으로 맞췄습니다. `Claude 재개` 단축어는 **⌃⌥Z** 그대로입니다.
- **단위 테스트**: `SlackCommandsTest` 를 ⌃⇧E 기준으로 고치고 2건 추가(`log 단축키는 ALT 가 아니라 SHIFT 를 누른다`, `log 단축키 HID 리포트에는 Ctrl+Shift+E 비트가 실린다` — 수정자 바이트 0x03, 키 0x08, 이전 ⌃⌥E 와 다름 확인) — 기존 62건 포함 **총 64건 통과**.
- **버전**: versionName `0.2.8` / versionCode `10`, 헤더 `MacBLE v0.2.8`.

**S7 설치·확인 순서 (v0.2.8)**: 기존 앱 **덮어쓰기 설치**(같은 고정 서명 — 토큰·설정 유지) → 헤더 `MacBLE v0.2.8` 확인 → 맥북 Shortcuts 의 `Claude 로그 보내기` 단축어 키보드 단축키가 **⌃⇧E** 인지 확인 → `BLE HID 시작` → Slack `#claude-remote` 에 `!log` 를 보내 로그에 `단축키 명령 !log → CTRL+SHIFT+E` 가 찍히고 `[claude log] …` 메시지가 돌아오는지 확인합니다.

## v0.2.7 변경 사항 (이전 버전) — 한/영 입력 소스 자동 전환 (Ctrl+Space)

배경: v0.2.6 에서 한글 두벌식 입력이 실기기에서 확인됐지만, macOS 입력 소스는 한 번에 하나만 활성됩니다. 입력 소스가 `한국어 두벌식`이면 영문이 한글 자모로 찍히고, `ABC`면 한글이 빠집니다. 이제 한글/영문이 섞인 메시지는 **글자 종류가 바뀔 때마다 입력 소스를 자동으로 전환**합니다.

- **구간 나누기 (`InputSourcePlan.kt` 신규, 순수 로직)** — 전송할 텍스트를 연속 구간(run)으로 나눕니다.
  - **한글 구간**: 한글 음절(U+AC00~U+D7A3)·호환 자모(U+3131~U+3163, ㄱ~ㅣ).
  - **ASCII 구간**: 공백을 뺀 출력 가능한 ASCII — 영문·숫자·기호.
  - **공백·줄바꿈·탭·이모지(중립)**: **앞 구간에 붙입니다**(예: `한글 abc` → `[한글 ]` + `[abc]`). 공백·Enter·Tab 은 어느 입력 소스에서나 같은 키라 전환을 유발할 이유가 없습니다. 텍스트 맨 앞 공백은 뒤의 첫 구간에 붙이고, 중립 문자만 있는 텍스트는 전환도 상태 변경도 하지 않습니다. **숫자·기호는 ASCII(영문)** 구간으로 둡니다(`HidKeyMap` 이 US 배열 키 위치로 보내므로).
- **자동 전환**: 구간 종류가 바뀔 때마다 macOS 기본 단축키 **Ctrl+Space**(시스템 설정 > 키보드 > 키보드 단축키 > 입력 소스 > "이전 입력 소스 선택")를 HID(`CTRL+SPACE` = `HidKeyMap.parseShortcut("CTRL+SPACE")`)로 보내고 **200ms**(`SWITCH_DELAY_MS`, IME 가 전환을 인식할 시간) 뒤 다음 구간을 입력합니다. BLE/Classic 두 모드의 `sendText` 에 똑같이 적용됩니다. `!log`/`!cont` 단축키 명령(`SlackCommands`)과 에코 가드(`SlackEchoGuard`) 동작은 그대로입니다(자동 전환은 텍스트 입력에만 적용).
- **공용 설정 `auto_input_switch` (기본 켜짐)** — AppPrefs(SharedPreferences `macble_prefs`)에 저장하고, 앱 화면 **"한/영 입력 소스 자동 전환 (Ctrl+Space)"** 스위치로 켜고 끕니다. 꺼져 있으면 전환 키를 하나도 보내지 않고, 입력 소스 상태도 바꾸지 않습니다.
- **입력 소스 상태 추적 (`last_input_source`)** — 앱이 macOS 입력 소스를 직접 읽을 수 없어 **"마지막으로 타이핑한 구간 종류 = 현재 맥북 입력 소스"** 로 가정해 저장합니다(앱 재시작에도 유지). 다음 메시지의 첫 구간이 기억된 종류와 다르면 먼저 Ctrl+Space 를 보냅니다. 모든 구간을 끝까지 성공적으로 입력했을 때만 상태를 확정하고, 전송 중간에 실패(기기 연결 해제 등)하면 상태를 바꾸지 않습니다. 추정값이 없는 첫 메시지는 **첫 구간 앞에서 전환 키를 보내지 않습니다**(어느 소스인지 모르는 채 보내면 반대로 바뀔 수 있음). 첫 구간을 입력한 뒤부터 종류를 기억합니다.
- **사용 방법 / 한계**:
  - 앱에서 토글을 켜 두면(기본 켜짐) Slack 메시지든 수동 전송이든 섞인 문장을 그대로 보내면 됩니다. 화면에 `기억된 입력 소스: 한글 / 영문(ABC) / 알 수 없음` 이 표시됩니다.
  - 맥북 **시스템 설정 > 키보드 > 키보드 단축키 > 입력 소스** 의 **"이전 입력 소스 선택"** 이 기본값 **⌃Space(Ctrl+Space)** 여야 합니다.
  - **한계**: 맥북 입력 소스를 **사용자가 손으로 바꾸면** 앱의 기억(추정값)과 실제가 어긋납니다. 그럴 때는 현재 소스와 같은 종류의 메시지를 한 번 보내 상태를 맞추거나, 토글을 꺼서 수동으로 맞춰 쓰세요. 입력 소스가 `한국어 두벌식`·`영문(ABC)` 두 개이고 단축키가 기본값일 때를 전제합니다(세 개 이상이면 Ctrl+Space 는 "이전 소스"로 돌아가 기대와 다를 수 있음).
- **단위 테스트**: `InputSourcePlanTest` 15건(한글만·영문만·섞인 문장 `한글 abc 한글`·공백 앞 구간 붙이기·숫자/기호 ASCII·상태 추적 시 전환 키 횟수·첫 메시지 추정 불가 처리·`auto_input_switch=off` 전환 0개·중립 문자만·Ctrl+Space 키 확인) — 기존 47건 포함 **총 62건 통과**.
- **버전**: versionName `0.2.7` / versionCode `9`, 헤더 `MacBLE v0.2.7`.

**S7 설치·테스트 순서 (v0.2.7)**: 기존 앱 **덮어쓰기 설치**(같은 고정 서명 — 토큰·설정 유지) → 헤더 `MacBLE v0.2.7` 확인 → `BLE HID 시작` → 맥북 **시스템 설정 > 키보드 > 키보드 단축키 > 입력 소스** 에서 "이전 입력 소스 선택"이 **⌃Space** 인지 확인 → 맥북 입력 소스를 아무 쪽이나 두고 앱 수동 전송 또는 Slack `#claude-remote` 에 `한글 abc 한글` 을 보내 로그에 `입력 소스 자동 전환 2회(Ctrl+Space) — 현재 추정: 한글` 이 찍히고 맥북에 `한글 abc 한글` 이 그대로 입력되는지 확인 → 다음 메시지로 `hello` 를 보내 첫 구간 앞 전환 1회로 영문이 입력되는지 확인합니다.

## v0.2.6 변경 사항 (이전 버전) — Slack 에코 방지 · 우리 봇 메시지 입력 · 한글 두벌식 · 단축키 명령

배경: v0.2.5(BLE HID)로 S7→맥북 텍스트 입력과 Slack Socket Mode 수신은 성공했으나, 맥북에서 Slack 창이 앞에 떠 있으면 앱이 HID 로 입력한 글이 그대로 Slack 으로 다시 전송되어 같은 메시지가 이벤트로 되돌아오고, 앱이 또 입력하는 **에코 무한 반복**이 생겼습니다.

- **에코 방지 (`SlackEchoGuard.kt` 신규)**: 방금 HID 로 입력을 마친 글과 같은 내용이 **6초(`DEFAULT_WINDOW_MS`) 안에** Slack 메시지로 돌아오면 에코로 보고 다시 입력하지 않습니다(로그 `에코 무시: …`). 판정 창은 `sendText` 의 `onFinished` 콜백에서 **타이핑을 마친 시점**부터 세므로 4000자 로그 같은 긴 글도 자기 에코를 막습니다. `!log`/`!cont` 단축키 명령은 텍스트로 입력하지 않고 에코 기록 대상에도 넣지 않습니다.
- **우리 봇 메시지도 HID 로 입력 (`SlackMessageFilter.kt` 신규)**: `bot_id` 가 있어도 **우리 봇(`claude-bt`)이 보낸 메시지**는 통과시킵니다. `subtype` 이 있는 이벤트(편집·삭제·`channel_join` 등)와 **다른 봇** 메시지는 계속 무시합니다.
  - Bot Token 으로 `https://slack.com/api/auth.test` 를 호출해 얻은 `bot_id`/`user_id` 를 허용 목록에 더하고(예: `claude-bt` 토큰 → bot_id `B0D03PJKCHG`, user_id `U0D07L34V6G`), 토큰이 없거나 호출이 실패하면 관찰된 상수 `B0CV8BEHW1H`(bot_id)·`U0B5ULEL9N2`(user) 로 폴백합니다. 두 곳 모두 허용합니다. 토큰은 저장소·로그에 남지 않습니다.
  - Slack CLI/봇이 보낸 테스트 메시지(`MacBLE 테스트 123` 등, `bot_id=B0CV8BEHW1H`, `subtype` 없음)가 이제 통과합니다.
- **한글 입력 — 두벌식 자모 → 키 위치 매핑 (`HidKeyMap.kt`)**: 한글 음절(U+AC00~U+D7A3)을 초성/중성/종성으로 분해해 두벌식 QWERTY 키 위치로 보냅니다. 겹자음(ㄲㄸㅃㅆㅉ)과 ㅒ·ㅖ 는 Shift 조합, 겹모음(ㅘㅙㅚㅝㅞㅟㅢ)과 겹받침(ㄳㄵㄶㄺㄻㄼㄽㄾㄿㅀㅄ)은 키 연속으로 처리합니다. 호환 자모 단독(`ㅋㅋ`, `ㅏ`)도 보냅니다.
  - **한글은 맥북 입력 소스가 `한국어 두벌식`일 때 지원**됩니다. 영문·숫자·기호·명령어는 맥북 입력 소스가 `영문(ABC)`일 때 입력됩니다(macOS 는 한 입력 소스만 활성되므로 한글과 영문이 섞인 글은 한쪽이 어긋날 수 있습니다).
  - 예: `한글` → `gksrmf`(ㅎ g · ㅏ k · ㄴ s · ㄱ r · ㅡ m · ㄹ f), `값` → `rkqt`, `뷁` → `qnpfr`, `깎` → Shift+r, k, Shift+r.
- **단축키 명령 (`SlackCommands.kt` 신규)**: 슬랙에서 받은 메시지가 정확히 `!log` 이면 텍스트 대신 **⌃⌥E (`CTRL+ALT+E`, v0.2.9 에서 ⌃⇧E → ⌃⌥E 원복)** 를, `!cont` 이면 **⌃⌥Z (`CTRL+ALT+Z`)** 를, `!wake`(대소문자 무시, v0.2.9)이면 **Left Shift 단독(`SHIFT`)** 을 현재 모드(BLE/Classic)의 `sendShortcut` 으로 보냅니다. 정의는 맥북 Shortcuts 단축어(`mac/send-claude-log.sh`, `mac/continue-claude.sh`)와 같습니다. 명령 텍스트는 입력하지 않으며 에코 가드에도 걸리지 않습니다(앞뒤 공백 허용, 정확히 그 명령일 때만).
- **단위 테스트**: `HidKeyMapTest` 한글 4건 추가(한글·겹받침·겹자음/Shift 모음·단독 자모/혼합), `SlackEchoGuardTest` 5건, `SlackMessageFilterTest` 6건, `SlackCommandsTest` 3건 — 기존 29건 포함 **총 47건 통과**.
- **버전**: versionName `0.2.6` / versionCode `8`, 헤더 `MacBLE v0.2.6`.

**S7 설치·테스트 순서 (v0.2.6)**: 기존 앱 **덮어쓰기 설치**(같은 고정 서명 — 토큰·설정 유지) → 헤더 `MacBLE v0.2.6` 확인 → 기존 v0.2.5 페어링(`MacBLE Keyboard`)은 그대로 두고 **`BLE HID 시작`** → 맥북 Slack `#claude-remote` 에 `!log`·`!cont` 테스트, 한글은 맥북 입력 소스를 `한국어 두벌식`으로 두고 앱 수동 전송 또는 Slack 한글 메시지로 확인(맥북 Slack 창이 앞에 있어도 같은 글이 두 번 입력되지 않음).

## v0.2.5 변경 사항 (이전 버전) — BLE HID over GATT 키보드 모드 추가

증상: S7(LineageOS 18.1)에서 Classic BT(`BluetoothHidDevice`)는 맥북·아이폰에서 `연결됨 → 프로토콜 모드: Report → 즉시 해제됨` 이 반복됐습니다(v0.2.4 의 Report ID 1·outQos 로도 동일). Android 의 Classic BT 는 Class of Device 가 스마트폰(`0x5A020C`)으로 고정돼 있고 앱이 바꿀 공개 API 가 없습니다.
v0.2.5 는 **BLE Peripheral 기반 HID over GATT (`BluetoothGattServer` + `BluetoothLeAdvertiser`)** 모드를 추가해 Classic BT 를 우회합니다. 기존 Classic 모드도 남아 있고, 앱 화면 위의 **HID 모드** 에서 `Classic HID` / `BLE HID` 를 전환합니다(기본값 **BLE HID**, 선택값은 SharedPreferences 에 저장).

- **`BleHidKeyboardManager.kt` 신규** — `BleHidDescriptor`(순수 상수) + `BleHidKeyboardManager`(GATT 서버·광고·알림 전송):
  - `BluetoothAdapter.isMultipleAdvertisementSupported` 확인(미지원 시 로그·화면에 명확한 오류).
  - **GATT 서비스 3개를 하나씩 순서대로 등록** (`addService` → `onServiceAdded` → 다음 서비스; Android 스택에서 안정적, kshoji `HidPeripheral` 과 같은 방식):
    - **HID Service (`0x1812`)**:
      - `HID Information` (`0x2A4A`, READ): `01 11 00 02` (HID v1.11, normally connectable)
      - `Report Map` (`0x2A4B`, **READ_ENCRYPTED**): 기존 `HidDescriptor.REPORT_DESCRIPTOR` 재사용 (Report ID 1 `0x85 0x01` 포함)
      - `HID Control Point` (`0x2A4C`, WRITE_NO_RESPONSE)
      - `Protocol Mode` (`0x2A4E`, READ | WRITE_NO_RESPONSE, 기본 `0x01` Report)
      - `Boot Keyboard Input Report` (`0x2A22`, READ_ENCRYPTED | NOTIFY + CCCD `0x2902`)
      - `Input Report` (`0x2A4D`, READ_ENCRYPTED | NOTIFY + CCCD `0x2902` READ/WRITE_ENCRYPTED + Report Reference `0x2908` READ_ENCRYPTED `[0x01, 0x01]` = Report ID 1 Input)
      - `Output Report` (`0x2A4D`, READ_ENCRYPTED | WRITE | WRITE_NO_RESPONSE + Report Reference `0x2908` READ_ENCRYPTED `[0x01, 0x02]` = Report ID 1 Output)
    - **Battery Service (`0x180F`)**: `Battery Level` (`0x2A19`, READ | NOTIFY, 기본 100%)
    - **Device Information Service (`0x180A`)**: `PnP ID` (`0x2A50`, READ) `02 5E 04 45 00 01 00`, `Manufacturer Name` (`0x2A29`) `"hoonyplus"`, `Model Number` (`0x2A24`) `"MacBLE Keyboard"`
  - **Report ID 규칙**: HoG 에서는 Report Reference Descriptor 가 Report ID 를 나르므로, 디스크립터의 `0x85 0x01` 은 유지하되 notification 값은 **Report ID 바이트를 뺀 8바이트**만 보냅니다(`HidKeyMap.reportFor` 그대로, `notifyCharacteristicChanged`).
  - **BLE 광고 (`BluetoothLeAdvertiser`)**: `ADVERTISE_MODE_LOW_LATENCY`, `connectable=true`, `timeout=0`, `TX_POWER_HIGH`.
    - ADV = Flags(3B) + 16-bit UUID `0x1812`(4B) + 디바이스 이름 `MacBLE Keyboard`(15B → 17B) = **26/31바이트** (한도 이내, 로그로 계산값 출력). Scan Response = Battery Service `0x180F`.
    - 이름이 길어 31바이트를 넘으면(`DATA_TOO_LARGE` 또는 사전 계산) 디바이스 이름을 **Scan Response 로 옮겨** 자동 재시도합니다.
    - 참고: GAP `Appearance`(Keyboard `0x03C1`)는 Android `AdvertiseData.Builder` 에 공개 메서드가 없어 광고에 넣을 수 없습니다 — v0.2.5~v0.3.1 에서는 상수(`BleHidDescriptor.APPEARANCE_*`)로 두고 광고 설정 로그에 기록만 했고, **v0.3.2 부터 GATT GAP 서비스(`0x1800`)의 Appearance characteristic(`0x2A01`, `C1 03`)로 노출을 시도**합니다(위 "v0.3.2 변경 사항").
  - **페어링/연결 콜백 로그** (실기기 진단이 로그 한 장에 끝나도록):
    - `onConnectionStateChange`(연결됨/해제됨·status·bond·유지시간), `onMtuChanged`, `onServiceAdded`
    - `onCharacteristicReadRequest` / `onCharacteristicWriteRequest` (Protocol Mode·HID Control Point·Output LED)
    - `onDescriptorReadRequest` / `onDescriptorWriteRequest` (**CCCD 구독 활성화 여부** 표시)
    - 연결 시 아직 본딩 전이면 `device.createBond()` 요청(폰에 페어링 확인 창), 본딩 상태 변경 방송(`ACTION_BOND_STATE_CHANGED`) 로그.
    - 연결이 끊기면 BLE 광고를 자동 재시작합니다.
  - **상태 표시**: 연결 + Input Report CCCD 구독(알림 활성화)이 끝나면 `CONNECTED`(`연결됨 — 알림 구독됨`). 화면에 `BLE 광고 / CCCD 알림 구독 / MTU` 를 표시합니다.
- **모드 통합 (`MainActivity.kt`, `MacBleApp.kt`, `AppPrefs.kt`)**:
  - 연결 상태 카드 위에 **HID 모드** 버튼 두 개(`BLE HID` / `Classic HID`, 기본 `BLE HID`). 전환하면 실행 중인 HID 를 중지하고 선택값을 `macble_prefs`의 `hid_mode` 에 저장합니다.
  - **Slack Socket Mode 수신 → 현재 활성 모드(BLE/Classic)의 `sendText` 로 자동 라우팅**. 수동 전송 테스트·단축키도 선택된 모드로 보냅니다.
  - 버튼 라벨 `BLE HID 시작` / `BLE HID 중지`. Classic 전용 UI(폰 검색 가능하게·페어링된 기기 연결/해제)는 Classic 모드에서만 표시.
- **권한**: `BLUETOOTH_ADVERTISE`(Android 12+ 런타임, 이하는 `BLUETOOTH_ADMIN`), `ACCESS_FINE_LOCATION`(Android 11 이하 호환, maxSdk 30), `android.hardware.bluetooth_le` feature(required=false) 추가.
- **단위 테스트**: `BleHidDescriptorTest` 9개 추가 — HoG UUID(`0x1812`/`0x180F`/`0x180A`·characteristic·descriptor) 값, HID Information `01 11 00 02`, PnP ID, Report Reference `[1,1]`/`[1,2]`, Report Map 의 Report ID 1 재사용, **Report ID 바이트를 뺀 8바이트 페이로드**, Appearance `0x03C1`(C1 03), Protocol Mode/배터리 기본값, **광고 패킷 크기 계산(<=31B, Scan Response 분리 포함)**. 기존 20개 포함 **총 29개 통과**.
- **버전**: versionName `0.2.5` / versionCode `7`, 헤더 `MacBLE v0.2.5`.

**S7 테스트 순서 (v0.2.5)**: 기존 앱 덮어쓰기 설치 → **맥북/아이폰 Bluetooth 에서 기존 `MacBLE Keyboard` 삭제(기기 잊기)** → 앱에서 **`BLE HID` 모드** 선택 확인 → **`BLE HID 시작`** → 상태 `BLE 광고 중` 확인 → 아이폰/맥북 Bluetooth 에서 **`MacBLE Keyboard` 새 페어링** → 폰의 페어링 요청 수락 → 상태 `연결됨 — 알림 구독됨` → 수동 전송으로 키 입력 확인.

## v0.2.4 변경 사항 (이전 버전)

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
- **v0.3.3 debug APK**: <https://github.com/hoonyplus/mac-android-bluetooth/releases/download/v0.3.3/macble-debug.apk>
  (버전 이름 자산: <https://github.com/hoonyplus/mac-android-bluetooth/releases/download/v0.3.3/macble-v0.3.3-debug.apk>)
  - 기존에 저장해 둔 v0.2.0 링크(<https://github.com/hoonyplus/mac-android-bluetooth/releases/download/v0.2.0/macble-v0.2.0-debug.apk>)로 받아도 같은 v0.3.3 파일이 내려옵니다.
  - 이전 릴리스 v0.3.2: <https://github.com/hoonyplus/mac-android-bluetooth/releases/tag/v0.3.2>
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
   (키: `slack_app_token`, `slack_bot_token`, `slack_channel_id`, `slack_auto_enter`, `keep_screen_on`, `bluetooth_name`, `hid_mode`, `auto_input_switch`, `last_input_source`)

## 사용 순서

### 0) BLE HID 모드 (기본값, v0.2.5) — 아이폰/맥북 새 페어링

1. 맥북과 아이폰 Bluetooth 설정에서 기존 `MacBLE Keyboard` 기기를 **삭제(기기 잊기)** 합니다.
2. 앱 위쪽 **HID 모드** 가 **BLE HID** 인지 확인하고 **BLE HID 시작** 을 누릅니다.
   - 상태가 `BLE 광고 중` 이 되고 로그에 `광고 데이터: ADV … 26/31바이트` 가 남습니다.
3. 아이폰/맥북 Bluetooth 에서 새 기기 검색 → **`MacBLE Keyboard`** 선택 → 폰에 뜨는 페어링 요청을 수락합니다.
4. 상태가 `HID 등록: 등록됨 — 연결됨`, `CCCD 알림 구독: 됨` 이 되면 수동 전송 테스트로 확인합니다.
   - 연결이 끊기면 BLE 광고가 자동으로 다시 시작됩니다.
5. Classic 방식으로 돌아가려면 **Classic HID** 버튼을 누르고 아래 순서를 따릅니다.

### 1) Classic HID 키보드 시작 → 맥북 페어링 → 폰에서 연결 (HID 모드 = Classic HID)

0. **v0.2.4 부터(새 디스크립터)**: 맥북과 아이폰에서 기존 `MacBLE Keyboard` 페어링을 **삭제(기기 잊기)** 한 뒤 아래 순서로 다시 페어링하세요. (v0.2.5 부터는 기본 모드가 `BLE HID` 이므로 Classic 을 쓰려면 **Classic HID** 버튼을 먼저 누르세요.)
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

> **한글·입력 소스 주의**: USB HID 키보드는 하드웨어 키 위치만 보냅니다. MacBLE 은 이 위치를 US 배열(영문 ABC)과 한글 두벌식으로 매핑하고, v0.2.7 부터 글자 종류가 바뀔 때마다 Ctrl+Space 로 입력 소스를 자동 전환합니다(기본 켜짐, 화면 토글).
> - **자동 전환 켜짐(기본)**: 한글/영문(숫자·기호 포함)이 섞인 문장도 구간마다 입력 소스를 바꿔 입력합니다. 맥북 입력 소스가 `한국어 두벌식`·`영문(ABC)` 둘이고 단축키 "이전 입력 소스 선택"이 **⌃Space** 여야 합니다.
> - **자동 전환 꺼짐**: 예전처럼 지금 입력 소스 그대로 입력합니다 — 한글은 입력 소스가 `한국어 두벌식`일 때, 영문·숫자·기호는 `영문(ABC)`일 때 그대로 입력됩니다.
> - 이모지처럼 US 배열에도 두벌식에도 없는 문자는 건너뛰고 로그에 개수를 표시합니다.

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

### 3-1) 한/영 입력 소스 자동 전환 (v0.2.7, 기본 ON)

- 앱 화면 **"한/영 입력 소스 자동 전환 (Ctrl+Space)"** 스위치로 켜고 끕니다(`auto_input_switch`).
- 켜져 있으면 메시지를 한글/ASCII 구간으로 나눠 구간 종류가 바뀔 때마다 Ctrl+Space 를 보내고 200ms 뒤 다음 구간을 입력합니다.
- 마지막으로 입력한 구간 종류를 맥북 입력 소스로 기억합니다(`last_input_source` — 앱 재시작에도 유지). 다음 메시지의 첫 구간이 기억과 다르면 먼저 Ctrl+Space 를 보냅니다. 추정값이 없는 첫 메시지는 첫 구간 앞에서 전환하지 않습니다.
- **한계**: 맥북 입력 소스를 손으로 바꾸면 기억된 상태와 어긋납니다. 화면의 `기억된 입력 소스` 를 확인하고 현재 소스와 같은 종류의 메시지를 한 번 보내 맞추세요. 맥북 **시스템 설정 > 키보드 > 키보드 단축키 > 입력 소스 > "이전 입력 소스 선택"** 이 **Ctrl+Space** 기본값이어야 합니다.

### 4) Slack Socket Mode 수신 (선택)

Slack 앱 설정이 필요합니다.

1. Slack API 사이트(<https://api.slack.com/apps>)에서 앱을 만들고:
   - **Socket Mode** ON
   - **App-Level Token** 생성 (스코프 `connections:write`) → `xapp-…`
   - **OAuth & Permissions** 에서 Bot Token 확인 → `xoxb-…`, 봇을 메시지를 받을 채널에 초대
   - 채널 ID 확인 (`C…`, 채널 정보/URL 에서 확인)
2. MacBLE 앱의 **Slack Socket Mode 수신** 영역에
   - `App-Level Token (xapp-...)`
   - `Bot Token (xoxb-..., 저장만 함)` — v0.2.6 부터 수신 연결 시작 시 `auth.test` 로 우리 봇 ID를 확인하는 데에만 사용합니다(토큰은 화면·로그·저장소에 남지 않음)
   - `Channel ID (C...)`
   - `수신 메시지 입력 후 자동 Enter` 체크박스
   를 입력하고 오른쪽 스위치를 **ON** 합니다.
3. 연결되면 상태가 `Slack Socket Mode: 연결됨` 이 되고, 해당 채널에 새로 보낸 메시지(사람 또는 우리 봇 `claude-bt`)가
   MacBook 에 HID 키보드로 자동 입력됩니다(+ 자동 Enter 옵션).
   - `subtype` 이 있는 메시지(편집·삭제·`channel_join` 등), **다른 봇**의 메시지, 다른 채널 메시지는 무시합니다.
   - **우리 봇(`claude-bt`)이 보낸 메시지도 입력합니다**(v0.2.6) — Bot Token `auth.test` 로 확인한 봇 ID + 폴백 상수 `B0CV8BEHW1H`/`U0B5ULEL9N2`.
   - 방금 입력한 글과 같은 내용이 **6초 안에** 돌아오면 에코로 보고 다시 입력하지 않습니다(`SlackEchoGuard`, v0.2.6).
   - 메시지가 정확히 `!log` 이면 ⌃⌥E(v0.2.9), `!teams`(대소문자 무시)이면 ⌃⌥T(v0.3.1), `!cont` 이면 ⌃⌥Z, `!wake`(대소문자 무시)이면 Left Shift 단독 단축키만 보냅니다(`SlackCommands`, v0.2.6 — 텍스트로 입력하지 않음). v0.3.0: `!unlock`(대소문자 무시)이면 저장된 맥북 잠금해제 암호를 Shift → 1500ms → ASCII 직접 매핑 → Enter 로 보냅니다(미설정·보낼 수 없는 문자면 아무 키도 보내지 않음).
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
- 매핑: US 배열 ASCII(영문 대/소문자, 숫자, 기호, 공백, Tab, Enter, Backspace, Esc) + 한글 두벌식(v0.2.6 — 한글 음절 분해·겹모음/겹받침/Shift 조합),
  단축키 파서(`CMD+K`, `CMD+SPACE`, `CTRL+C`, `CMD+SHIFT+Z`, `OPT+LEFT`, `F1`~`F12` 등)
- **한/영 입력 소스 자동 전환 (v0.2.7, `InputSourcePlan.kt`)**: `InputSourceSegmenter.segment` 가 텍스트를 한글/ASCII/중립 구간으로 나누고(공백·줄바꿈은 앞 구간, 숫자·기호는 ASCII), `plan(text, currentSource, autoSwitch)` 이 구간별 `switchBefore`·전환 횟수·결과 상태를 계산합니다. BLE·Classic `sendText` 가 구간마다 `Ctrl+Space`(`SWITCH_STROKE`, 200ms 지연) 후 해당 구간의 키를 보내고, **전체 성공 시에만** 마지막 구간 종류를 `AppPrefs.lastInputSource` 에 저장합니다. 설정 `auto_input_switch`(기본 ON)가 꺼지면 전환 0회·상태 유지.
- 모든 키 입력은 하나의 Mutex 로 직렬화해 수동 입력과 Slack 입력이 섞이지 않습니다.

### BLE HID over GATT (`BleHidKeyboardManager.kt`, v0.2.5)

- `BluetoothGattServer`(peripheral) + `BluetoothLeAdvertiser` — Classic BT(`BluetoothHidDevice`) 를 쓰지 않습니다.
- 서비스 3개를 `addService` → `onServiceAdded` 순서로 등록: HID Service `0x1812`(characteristic 7개), Battery `0x180F`, Device Information `0x180A` (위 v0.2.5 변경 사항의 표 참고).
- Report Map·Report Reference·Input Report 는 iOS 호환을 위해 encrypted read 권한(`PERMISSION_READ_ENCRYPTED`). Report Map·CCCD 는 Silicon Labs BLE HID 가이드·kshoji `BLE-HID-Peripheral-for-Android` 와 같은 권한 구성입니다.
- 키 입력: `HidKeyMap.reportFor(...)` 로 만든 **Report ID 없는 8바이트**를 `notifyCharacteristicChanged` 로 전송 (Android 13+ 는 value 인자 overload, 그 이하는 `characteristic.value = …` 후 전송). key down → 24ms → key up(0) → 12ms + 8ms 간격.
- 광고: `LOW_LATENCY`, connectable, timeout 0, TX power HIGH, ADV = `0x1812` + 이름(26/31B), Scan Response = `0x180F`. `DATA_TOO_LARGE` 시 이름을 Scan Response 로 옮겨 재시도. 연결이 끊기면 광고 재시작.
- `isMultipleAdvertisementSupported=false` 면 명확한 오류 로그·메시지(`Classic HID 모드를 쓰세요`).
- 텍스트 변환·단축키 파서·Mutex 직렬화는 Classic 과 같은 `HidKeyMap` 을 재사용합니다.

### Slack Socket Mode (`SlackSocketManager.kt`)

- `POST https://slack.com/api/apps.connections.open` (Bearer `xapp-…`) → `url`(wss://…)
- OkHttp WebSocket 연결, 30초마다 `{"type":"ping"}` (프로토콜 ping 도 30초)
- 수신한 모든 envelope 는 `{"envelope_id": "..."}` 로 즉시 ACK
- `events_api` → `payload.event`: `type == "message"`, `channel == Channel ID`, `subtype` 없음, 비어 있지 않은 `text` 만 처리.
  - v0.2.6: `bot_id` 가 있어도 **우리 봇**이면 통과(`SlackMessageFilter` — `auth.test` 로 얻은 `bot_id`/`user_id` + 폴백 상수 `B0CV8BEHW1H`/`U0B5ULEL9N2`), 다른 봇 메시지는 무시.
  - v0.2.6: 방금 입력한 글과 같은 메시지가 6초 안에 돌아오면 에코로 보고 무시(`SlackEchoGuard`). 판정 창은 타이핑 완료(`sendText` `onFinished`) 시점부터 센다.
  - v0.2.6: `!log` → `CTRL+ALT+E`, `!cont` → `CTRL+ALT+Z` 단축키 전송(`SlackCommands`, 현재 HID 모드의 `sendShortcut`). v0.2.8 에서 `!log` 는 `CTRL+SHIFT+E` 로 바뀌었다가 v0.2.9 에서 `CTRL+ALT+E` 로 원복. v0.2.9: `!wake` → `SHIFT`(Left Shift 단독). v0.3.0: `!unlock` → `sendUnlockSequence`(Shift → 1500ms → ASCII 직접 매핑 → Enter, 원문 미로깅). v0.3.1: `!teams` → `CTRL+ALT+T`(대소문자 무시).
- `event_id` 중복 제거(최근 200건), `disconnect`·`pong.refresh_requested` 시 재연결
- 지수 백오프(1→2→4→8→16→30초)로 재연결, 토큰 오류는 재시도하지 않고 오류 표시

### 권한

- Android 12 (API 31) 이상: `BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN`, `BLUETOOTH_ADVERTISE`(BLE HID 광고) 런타임 요청 (`setName`·`getName`·`connect`·`disconnect`·`bondedDevices` 에 필요)
- Android 13 (API 33) 이상: `POST_NOTIFICATIONS` 런타임 요청
- Android 11 (API 30) 이하: `BLUETOOTH`, `BLUETOOTH_ADMIN` (설치 시 부여, 런타임 요청 없음), `ACCESS_FINE_LOCATION`(maxSdk 30, BLE 스캔/광고 호환 선언)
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
git tag v0.3.3
git push origin v0.3.3
```

로컬 빌드(JDK 17 + Android SDK platform 34):

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
# 결과: app/build/outputs/apk/debug/app-debug.apk
```

- minSdk 28 (Android 9) / compileSdk·targetSdk 34
- Kotlin 2.0.20, AGP 8.5.2, Gradle 8.7, Jetpack Compose, OkHttp 4.12.0
- versionName `0.3.3` / versionCode `15`

## 폴더 구조

```
app/src/main/java/com/hoonyplus/macble/
  MainActivity.kt          화면(Compose): HID 모드 전환(BLE/Classic), 상태, 페어링된 기기 연결/해제, 블루투스 이름, 화면 켜짐 유지, 맥북 잠금해제 암호(v0.3.0), 수동 테스트, Slack 설정, 로그(v0.3.3 접힘형 뷰어)
  LogViewer.kt             (v0.3.3) 접힘형 계층 로그 뷰어(Compose) — 오늘 로그 → 시간대, 과거 로그 조회 → 월 → 날짜 → 시간대, 복사/지우기
  LogGrouping.kt           (v0.3.3) 시간대·날짜·월 그룹핑 순수 로직(최신 우선, 빈 시간대 숨김)
  MacBleApp.kt             Application + AppContainer (HID/BLE/Slack/설정/로그 공유, Slack 수신을 활성 모드로 라우팅)
  BleHidKeyboardManager.kt (v0.2.5, v0.3.2) BLE HID over GATT: GATT 서버(HID 0x1812·Battery 0x180F·Device Info 0x180A + GAP 0x1800/Appearance 0x2A01/Device Name 0x2A00 시도)·BLE 광고·CCCD 구독·알림 전송·진단 로그·BleHidDescriptor 상수
  HidKeyboardManager.kt    Classic BluetoothHidDevice 등록·연결(connect/disconnect/자동 재연결)·진단 로그·블루투스 이름
  HidKeyMap.kt             US 배열·한글 두벌식 HID 키 매핑, 단축키 파서, 리포트 생성
  SlackEchoGuard.kt        (v0.2.6) 에코 방지 — 방금 입력한 글과 같은 메시지가 6초 안에 돌아오면 무시
  SlackMessageFilter.kt    (v0.2.6) 우리 봇 메시지 허용·다른 봇/subtype 무시 판정
  SlackCommands.kt         (v0.2.6, v0.2.9, v0.3.0, v0.3.1) Slack 단축키 명령 `!log`(⌃⌥E)·`!teams`(⌃⌥T)·`!cont`(⌃⌥Z)·`!wake`(Left Shift 단독)·`!unlock` 파싱
  UnlockSequence.kt        (v0.3.0) `!unlock` 순수 로직 — Shift → 1500ms → ASCII 직접 매핑 → Enter, 미설정/보낼 수 없음 판정, 원문 없는 로그 문구
  UnlockSecretStore.kt     (v0.3.0) 맥북 잠금해제 암호 — Android Keystore AES-256/GCM 기기 내 암호화 저장
  SlackSocketManager.kt    apps.connections.open + WebSocket + 이벤트 처리 (+ auth.test 로 우리 봇 ID 확인)
  MacBleService.kt         Foreground Service (connectedDevice)
  AppPrefs.kt              설정 저장 (SharedPreferences `macble_prefs`: Slack 설정, 화면 켜짐 유지, 블루투스 이름, HID 모드 `hid_mode` — 기본 ble, `auto_input_switch` — 기본 true, `last_input_source`)
  InputSourcePlan.kt       (v0.2.7) 한/영 입력 소스 자동 전환 순수 로직 — 구간 나누기(InputSourceSegmenter)·전환 계획·InputSourceStore
  LogStore.kt              (v0.3.3) 화면 로그 — 날짜별 모드(오늘 로그 메모리 + 과거 날짜 지연 로드 + 자정 롤오버 + 복사/지우기) / 구형 단일 파일 모드 호환(최근 300줄)
  LogFilePersistence.kt    (v0.3.3) 날짜별 파일 `logs/YYYY-MM-DD.log`(최근 30일 보관, 일당 2,000줄 캡) 비동기 저장 · 구형 `macble-log.txt` 마이그레이션
  CrashReport.kt           크래시 리포트 텍스트 생성·파싱·비밀값 가림 (JVM 단위 테스트 대상)
  CrashHandler.kt          전역 크래시 핸들러 + 크래시 파일 저장/조회/삭제 (Download/MediaStore/내부 저장소)
app/src/test/java/com/hoonyplus/macble/HidKeyMapTest.kt  키 매핑 단위 테스트
app/src/test/java/com/hoonyplus/macble/CrashReportTest.kt  크래시 리포트·로그 영속화 단위 테스트
app/src/test/java/com/hoonyplus/macble/LogDatedStoreTest.kt  (v0.3.3) 날짜/월/시간대 그룹핑·빈 시간대 숨김·날짜 라인 파싱·자정 롤오버·30일 보관 정리·구형 마이그레이션·지우기 단위 테스트
app/src/test/java/com/hoonyplus/macble/BleHidDescriptorTest.kt  (v0.2.5, v0.3.2) HoG 상수·Report Reference·광고 패킷 크기·GAP 0x1800/Appearance 0x2A01/Device Name 0x2A00 read 응답 단위 테스트
app/src/test/java/com/hoonyplus/macble/SlackEchoGuardTest.kt  (v0.2.6) 에코 방지(6초 창) 단위 테스트
app/src/test/java/com/hoonyplus/macble/SlackMessageFilterTest.kt  (v0.2.6) 봇 메시지 판정 단위 테스트
app/src/test/java/com/hoonyplus/macble/SlackCommandsTest.kt  (v0.2.6, v0.2.9, v0.3.0, v0.3.1) 단축키 명령 파싱·⌃⌥E·`!teams` ⌃⌥T·`!wake` Shift 단독·`!unlock` 단위 테스트
app/src/test/java/com/hoonyplus/macble/UnlockSequenceTest.kt  (v0.3.0) `!unlock` 시퀀스 순서·미설정 무시·Ctrl+Space 미개입·원문 미로깅 단위 테스트
app/src/test/java/com/hoonyplus/macble/InputSourcePlanTest.kt  (v0.2.7) 입력 소스 구간·전환 계획·상태 추적 단위 테스트
legacy/mac_server.py       (레거시) Android 8 BLE GATT 서버 — 지금은 불필요
s7-lineageos/              (참고) Galaxy S7 LineageOS 설치 도우미 (Windows)
.github/workflows/build.yml
```

## 문제 해결

- **v0.2.5 에서 같은 메시지가 무한 반복(에코)**: v0.2.6 의 `SlackEchoGuard` 가 방금 입력한 글과 같은 메시지가 6초 안에 돌아오면 무시합니다. 로그에 `에코 무시: …` 가 찍힙니다. 맥북 Slack 창이 앞에 있어도 루프가 생기지 않습니다.
- **한글이 입력되지 않거나 다른 글자가 됨**: 맥북 입력 소스를 `한국어 두벌식`으로 두세요. 영문·숫자·기호는 `영문(ABC)`일 때 정확합니다(한 입력 소스만 활성). v0.2.7 부터는 `한/영 입력 소스 자동 전환` 이 켜져 있으면 자동으로 전환합니다.
- **v0.2.7 자동 전환에서 영문이 한글로(또는 그 반대로) 찍힘**: 맥북 **시스템 설정 > 키보드 > 키보드 단축키 > 입력 소스** 의 "이전 입력 소스 선택"이 **⌃Space** 인지 확인하고, 입력 소스를 손으로 바꿨다면 원래 소스로 되돌리거나 현재 소스와 같은 종류의 메시지를 한 번 보내 기억값을 맞추세요. 토글을 꺼서 수동 모드로 쓸 수도 있습니다.
- **`!teams` 가 동작하지 않음**: 메시지 전체가 정확히 `!teams` 여야 합니다(앞뒤 공백 허용·대소문자 무시). 맥북 Shortcuts 앱에 Teams 로그 단축어(`send-claude-log-teams.sh`)가 **⌃⌥T** 로 등록돼 있고 `~/.macble/teams.env` 에 웹훅 URL 이 있어야 합니다([mac/README.md](mac/README.md)). 로그에 `단축키 명령 !teams → CTRL+ALT+T` 가 찍히는지 확인하세요.
- **`!log` / `!cont` 가 동작하지 않음**: 메시지 전체가 정확히 `!log` / `!cont` 여야 합니다(앞뒤 공백 허용). 맥북 Shortcuts 앱에 ⌃⌥E(`!log`)·⌃⌥Z(`!cont`) 단축어가 등록돼 있고 `Allow Running Scripts` 가 켜져 있어야 합니다([mac/README.md](mac/README.md)). v0.2.8 은 `!log` 에 ⌃⇧E 를 보내므로 단축어가 ⌃⌥E 라면 v0.2.9 이상으로 올리세요(v0.2.7·v0.2.9 는 ⌃⌥E).
- **`!wake` 를 보내도 화면 보호기가 안 풀림**: `!wake` 는 Left Shift 단독 탭으로 idle 타이머만 리셋합니다(로그인 잠금 해제·암호 입력 아님). 로그에 `단축키 명령 !wake → SHIFT` 가 찍히는지 확인하세요.
- **`!unlock` 이 아무것도 안 함**: 앱 로그에 `잠금해제 암호 미설정 (!unlock 무시)` 이면 앱의 **맥북 잠금해제 암호** 섹션에서 먼저 `저장`(`설정됨`)을 하세요. `단축키 명령 !unlock` 대신 `잠금해제 명령 !unlock 실행 (암호 전송 완료, N자)` 가 보이면 정상 전송입니다. 맥북 입력 소스가 한글(두벌식)이면 ASCII 키가 한글로 찍힐 수 있으니 `영문(ABC)` 상태에서 쓰세요(이 명령은 `Ctrl+Space` 자동 전환을 하지 않습니다). 화면 보호기 깨우기 뒤 암호 칸 포커스가 늦으면 1500ms 대기가 충분하지 않을 수 있습니다.
- **v0.2.5 에서 봇 메시지(`claude-bt` 로그·Slack CLI 테스트)가 입력되지 않음**: v0.2.6 에서 우리 봇 메시지를 허용하도록 고쳤습니다(`SlackMessageFilter`). 로그에서 `auth.test` 결과와 `메시지 수신 (봇 …)` 를 확인하세요.
- **v0.2.5 BLE HID 가 아이폰/맥북 목록에 안 보임**: `BLE HID 시작` 후 상태가 `BLE 광고 중` 인지 확인하세요. `BLE 광고 실패: DATA_TOO_LARGE` 면 이름이 너무 길어 자동으로 Scan Response 로 옮겨 재시도합니다(로그에 `광고 데이터(축소)`). `isMultipleAdvertisementSupported=false` 오류면 그 기기는 BLE peripheral 광고를 지원하지 않습니다.
- **BLE HID 연결 후 바로 끊김/키 입력 안 됨**: 호스트가 기존 `MacBLE Keyboard` 페어링을 캐시하고 있을 수 있습니다. 맥북/아이폰에서 기존 기기를 **삭제(기기 잊기)** 후 새로 페어링하세요. 로그에서 `DESC WRITE 요청: [Input Report] CCCD … value=[01 00]` 과 `CCCD 구독 활성화` 줄이 있는지 확인하세요. `Protocol Mode → Boot` 로 들어오면 Boot 모드(호스트가 Boot Protocol 선택) 상태입니다.
- **BLE HID 시작 시 `GATT 서버를 열지 못했습니다`**: 블루투스가 켜져 있는지, 다른 앱이 BLE 광고를 점유하고 있지 않은지 확인하세요.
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
