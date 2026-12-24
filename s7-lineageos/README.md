# S7 LineageOS 설치 도우미 (Windows)

> 갤럭시 S7 `SM-G930S` (Exynos, 코드네임 `herolte`)에 **LineageOS 17.1 (Android 10)** 또는 **18.1 (Android 11)** 을 올리는 Windows 원클릭 안내 스크립트입니다.
>
> **왜 올리나요?** 갤럭시 S7의 마지막 순정 버전은 Android 8.0.0(Oreo)인데, 맥북을 블루투스 키보드(HID)로 쓰는 `BluetoothHidDevice` API는 **Android 9.0(API 28)부터** 있습니다. LineageOS 17.1/18.1로 올리면 Android 10/11이 되어 이 기능을 쓸 수 있습니다. (비공식 빌드라 올린 뒤 HID 동작은 꼭 직접 테스트하세요!)

## 폴더 구성

| 파일 / 폴더 | 설명 |
|---|---|
| `run.bat` | 더블클릭으로 실행 (`powershell -ExecutionPolicy Bypass -File "%~dp0setup-s7-lineage.ps1"`) |
| `setup-s7-lineage.ps1` | 안내 스크립트 본체 (Windows 기본 탑재 PowerShell 5.1 이상) |
| `README.md` | 이 문서 |
| `files/` | **직접 받아 넣는 곳** (TWRP tar, LineageOS zip, GApps, Odin, 삼성 드라이버) — `.gitignore`로 Git 제외 |
| `tools/` | 스크립트가 자동으로 만드는 곳 (platform-tools/adb, 추출한 Odin) — `.gitignore`로 Git 제외 |
| `backup/` | 사전 백업 결과 (`backup/<YYYYMMDD_HHMM>/`) — `.gitignore`로 Git 제외 (개인 사진이 Git에 올라가지 않게 막아 둠) |

## 준비물

1. Windows 10/11 PC (64비트), 데이터 전송이 되는 USB 케이블 (충전 전용 케이블 X, 허브 X), 배터리 50% 이상
2. 이 저장소를 받아서(`git clone` 또는 ZIP 다운로드) **`s7-lineageos` 폴더를 PC에 복사**
3. 아래 파일을 받아 **`s7-lineageos/files/`** 안에 넣기

### files/ 에 넣을 파일

| 구분 | 자동 인식 파일 이름 | 받는 곳 | 필요 |
|---|---|---|---|
| TWRP (herolte) | `twrp-*-herolte.img.tar` | <https://twrp.me/samsung/samsunggalaxys7.html> → Download Links (International & Canada & Korea = herolte) | **필수** |
| LineageOS 17.1 (Android 10) | `lineage-17.1-*-herolte.zip` | <https://xdaforums.com/t/stable-lineageos-17-1-for-galaxy-s7-build-44.3980101/> | **둘 중 하나 필수** |
| LineageOS 18.1 (Android 11) | `lineage-18.1-*-herolte.zip` | <https://www.getdroidtips.com/lineageos-18-galaxy-s7-s7-edge/> (다운로드 링크 안내 글) | **둘 중 하나 필수** |
| MindTheGapps (선택) | `MindTheGapps-10.0*.zip` (LOS 17.1) / `MindTheGapps-11.0*.zip` (LOS 18.1) | <https://wiki.lineageos.org/gapps/> → Android 10: <https://github.com/MindTheGapps/10.0.0-arm64/releases/latest> / Android 11: <https://github.com/MindTheGapps/11.0.0-arm64/releases/latest> | 선택 (Google 앱) |
| Odin3 (Windows) | `Odin*.zip` 또는 `Odin*.exe` | <https://xdaforums.com/t/odin3-v3-13-1.2711451/> → `Odin3_v3.13.1.zip` | Windows에서 TWRP 올릴 때 필수 |
| 삼성 USB 드라이버 | `SAMSUNG_USB_Driver*.zip/.exe` 등 | <https://developer.samsung.com/android-usb-driver> | PC가 폰을 못 찾을 때 필수 |
| platform-tools (adb) | — | 스크립트가 자동 다운로드: <https://dl.google.com/android/repository/platform-tools-latest-windows.zip> | 자동 |

> 링크는 2026-12-25 기준으로 접속을 확인했습니다. XDA 등 비공식 배포 글은 내용이 바뀔 수 있으니 스레드의 최신 빌드와 설치 순서를 다시 확인하세요.

## 빠른 시작 (3분)

1. 폰: `설정 > 휴대전화 정보 > 소프트웨어 정보 > 빌드 번호` **7번 탭** → `개발자 옵션` 표시
2. 폰: `설정 > 개발자 옵션` → **`OEM 잠금 해제` ON**, **`USB 디버깅` ON**
3. 데이터 USB 케이블로 PC에 연결 → 폰 화면의 `USB 디버깅 허용` 창에서 **허용**
4. `files/` 에 위 파일들을 넣고 **`run.bat` 더블클릭** → 화면 안내를 따라 진행

## 스크립트가 하는 일 (자동) / 하지 않는 일 (직접)

**자동으로 하는 일**

- 안전 경고와 `YES` 직접 입력 확인 (그 전에 **사전 백업**을 먼저 묻습니다 — 기본 Y)
- **사전 백업**: `/sdcard` 주요 폴더(`DCIM`, `Pictures`, `Download`, `Documents`, `Music`, `Movies`, `VoiceRecorder` 등 **있는 폴더만**) → `backup/<YYYYMMDD_HHMM>/` 로 `adb pull`, 폴더별 파일 수·용량 요약, `installed-apps.txt`(`adb shell pm list packages -3`) 저장, (선택) `adb backup` 시도
- `adb`(platform-tools)가 없으면 Google 공식 ZIP을 `tools/` 에 자동 다운로드·압축 해제
- `files/` 점검: TWRP tar / LineageOS zip / GApps / Odin / 삼성 드라이버 존재 여부, 크기, **SHA256** 출력, `herolte` 이름 검증, LineageOS와 GApps의 Android 버전 일치 경고
- 연결된 기기 검증: `ro.product.model` 이 `SM-G930*`, `ro.product.device` 가 `herolte` 인지 확인 — 다르면 **즉시 중단**
- TWRP 진입 확인 후 **`adb push`**(기본) 또는 **`adb sideload`**(선택) 로 ZIP 전송 → 전송 후 크기(`wc -c`)와 해시(`sha256sum`) 검증
- 첫 부팅 후 `ro.build.version.release`(10/11), `ro.lineage.version`, `ro.product.device` 를 자동 조회해 설치 확인

**사람이 직접 하는 일 (일부러 자동화하지 않음)**

- 폰 설정 (개발자 옵션: OEM 잠금 해제, USB 디버깅)
- 폰 버튼 조합으로 다운로드 모드 / TWRP 진입
- Odin의 `Start` 클릭 (스크립트는 Odin 실행만 도와줍니다 — 관리자 권한으로 띄움)
- TWRP 화면 터치: `Format Data`, `Advanced Wipe`, `Install`
- 부트로더 / 리커버리 파티션 플래시 자동화는 **실패 시 벽돌 위험**이 커서 하지 않습니다

## 꼭 읽어 주세요 (되돌릴 수 없음)

- **전체 초기화**: 사진·연락처·앱·메시지 모두 삭제됩니다.
- **Knox 영구 해제(0x1)**: 삼성페이·삼성패스·보안폴더·일부 은행/인증 앱 **영구 사용 불가**, 삼성 공식 업데이트(OTA) 불가. 순정 펌웨어로 되돌려도 Knox는 돌아오지 않습니다.
- **비공식 LineageOS 빌드(herolte)**: 카메라·통화·블루투스 등 일부 기능에 문제가 있을 수 있습니다.
- **벽돌 위험**: 다른 기기용 파일을 올리면 부팅 불가. 복구하려면 SM-G930S 순정 펌웨어(Odin)가 필요합니다.
- 스크립트는 **모델이 다르면 즉시 중단**하고, 파일 이름에 `herolte` 가 없으면 사용하지 않지만, 최종 확인은 사람의 몫입니다.

## 사전 백업 (스크립트 4단계)

스크립트는 모델 검증(SM-G930\*) **직후**, `YES` 초기화 확인 **전에** 사전 백업 여부를 묻습니다(기본 Y).

**스크립트 백업이 하는 일** — 결과: `s7-lineageos/backup/<YYYYMMDD_HHMM>/`

- `/sdcard/` 폴더 중 **있는 것만** `adb pull`: `DCIM`, `Pictures`, `Download`, `Documents`, `Music`, `Movies`, `VoiceRecorder`, `Recordings`, `Alarms`, `Ringtones`, `Notifications`, `Podcasts`, `Books`, `Screenshots`, `Samsung`, `KakaoTalk`, `WhatsApp`, `Telegram`, `Android/media`
- 폴더별 **파일 수 / 용량** 요약 → `summary.txt`
- 설치된 서드파티 앱 목록 → `installed-apps.txt` (`adb shell pm list packages -3`)
- 선택(기본 아니오): `adb backup -apk -shared -all -f backup.ab`
  - 안드로이드 8에서 **대개 빈 파일이 되거나 실패**합니다.
  - **카카오톡 대화, 은행·인증 앱, 문자(SMS/MMS), 인증서, 로그인 세션은 포함되지 않습니다.**
  - 실행하면 폰 화면에 **[내 데이터 백업]** 버튼이 떠서 직접 눌러야 합니다.

**스크립트 백업이 못 하는 것 → 반드시 따로 백업하세요**

| 대상 | 방법 |
|---|---|
| 사진·연락처·문자·앱 목록·설정 | **Samsung Smart Switch (PC 버전)** 설치 → 폰 연결 → 백업 |
| 삼성 계정 데이터 | 설정 > 계정 및 백업 > 백업 |
| **카카오톡 대화** | 카카오톡 > 더보기 > 설정 > 채팅 > **채팅 백업** (또는 대화방 메뉴 > 대화 백업) |
| 연락처·캘린더 | 구글·삼성 계정 동기화가 켜져 있는지 확인 |
| 공인인증서·은행 앱 | 각 앱에서 별도로 내보내기/재발급 (초기화 후 다시 등록) |
| 가장 확실한 방법 | 폰을 PC에 연결 → 내 PC에서 폰 내부 저장소의 폴더를 직접 복사 |

> `backup/` 폴더는 `.gitignore` 에 넣어 두었습니다. 개인 사진·백업 파일이 Git에 올라가지 않습니다.

## 상세 단계 (스크립트 화면 안내와 같음)

### 1) 사전 준비 — 개발자 옵션

1. `설정 > 휴대전화 정보 > 소프트웨어 정보 > 빌드 번호` 7번 탭 → `개발자 옵션` 표시
2. `설정 > 개발자 옵션` → **`OEM 잠금 해제` ON** (경고 동의), **`USB 디버깅` ON**
3. `OEM 잠금 해제`를 켠 뒤 폰을 한 번 재부팅 (기기에 따라 초기화가 진행될 수 있음 — 백업 먼저!)
4. PC에 USB 케이블 연결 → 폰의 `USB 디버깅 허용`에서 **허용**

### 2) 다운로드 모드 진입

1. 폰 전원 OFF
2. **`볼륨↓ + 홈 + 전원`** 동시에 길게 → 경고 화면 → **`볼륨↑`** 로 계속
3. 다운로드 모드 화면 상단에서 **`OEM LOCK : OFF`** 확인
   - `OEM LOCK : ON` 이면 개발자 옵션의 OEM 잠금 해제가 꺼져 있는 것 → 중단!
   - `RMM STATE : Prenormal` 이 보이면 → 문제 해결(FAQ) 참고
4. 그 상태에서 USB 케이블을 PC에 연결

### 3) Odin으로 TWRP 플래싱

1. `Odin3 v3.13.1` 실행 (관리자 권한)
2. **[Options] 탭 → `Auto Reboot` 체크 해제 (필수!)**, `F.Reset Time` 은 그대로
3. **[AP]** 버튼 → `twrp-*-herolte.img.tar` 선택
   - `BL` `CP` `CSC` `USERDATA` 는 비워 둡니다 (AP 칸에만 TWRP tar)
4. COM 포트가 파란색으로 뜨면 **[Start]** → **`PASS!`** 확인

### 4) PASS 즉시 TWRP로 재부팅 (순정 리커버리로 덮어쓰기 방지)

1. 케이블 분리 → **`볼륨↓ + 홈 + 전원`** 길게 눌러 다운로드 모드 종료 (화면 꺼짐)
2. 화면이 꺼지는 순간 **`볼륨↑ + 홈 + 전원`** 길게 → TWRP 진입
3. TWRP 첫 화면 `Keep System Read only?` → **Swipe to Allow Modifications**
4. TWRP 화면이 보이면 스크립트에서 Enter → adb로 TWRP 연결을 자동 확인

### 5) 초기화 (Wipe)

1. TWRP 홈 > **Wipe** > **Format Data** > `yes` 입력 > 확인 (암호화 해제 — 필수)
2. TWRP 홈 > **Wipe** > **Advanced Wipe** > 아래 5개 체크 > **Swipe to Wipe**
   - `System` `Vendor` `Data` `Cache` `Dalvik/ART Cache`
   - `Internal Storage` `Micro SDCard` `USB-OTG` 는 **체크하지 마세요** (ZIP을 보낼 공간)
3. "Failed to mount /data" / 비밀번호 창이 나오면 Format Data가 안 된 것 → 1)부터 다시

### 6) ZIP 전송 (스크립트가 자동)

- 방법 선택:
  - **[1] adb push (추천)**: TWRP 메인 화면 상태에서 스크립트가 `adb push` 로 `/sdcard/` 에 복사 → 다음 단계에서 TWRP `Install`
  - **[2] adb sideload**: TWRP `Advanced > ADB Sideload > Swipe` 후 스크립트가 `adb sideload` 로 바로 설치
- 전송 후 크기(`wc -c`)와 SHA256(`sha256sum`)을 자동 비교합니다.

### 7) TWRP에서 ZIP 설치 (순서 중요!)

1. TWRP 홈 > **Install** > `/sdcard` > `lineage-...-herolte.zip` 선택 > Swipe to confirm Flash
2. **GApps를 쓰면 재부팅 전에 바로 이어서** `MindTheGapps-*.zip` 도 설치
   - LineageOS를 한 번이라도 부팅한 뒤 GApps를 설치하면 부팅 불가/충돌 — 순서를 꼭 지키세요
   - Install 화면의 `Add more Zips` 로 한 번에 추가해도 됩니다
3. **Back > Reboot > System**
   - `Install TWRP app?` 질문은 `Do Not Install`
   - `No OS installed!` 경고가 나오면 설치 실패 → 6)부터 다시
4. 첫 부팅은 5~15분 (검은 화면이어도 전원 끄지 말 것)

### 8) 첫 부팅 후 확인 (스크립트가 자동)

1. 폰에서 `설정 > 휴대전화 정보 > 빌드 번호` 7번 탭 → 개발자 옵션 → **USB 디버깅 ON**
2. 폰의 `USB 디버깅 허용`에서 **허용**
3. 스크립트가 최대 15분 기다린 뒤 아래를 자동 조회:

```bash
adb shell getprop ro.build.version.release   # 10 또는 11
adb shell getprop ro.lineage.version
adb shell getprop ro.product.device          # herolte
adb shell getprop ro.product.model           # SM-G930S
```

## 설치 후 체크리스트

- [ ] `설정 > 휴대전화 정보` 에서 LineageOS 버전 / Android 10 또는 11 확인
- [ ] Wi-Fi 연결, (GApps 설치 시) 구글 계정 로그인
- [ ] `설정 > 개발자 옵션 > USB 디버깅` 켜기 (PC와 adb 연결용)
- [ ] **MacBLE APK 설치**: <https://github.com/hoonyplus/mac-android-bluetooth/releases> (`v0.1.0` debug APK)
- [ ] 앱 실행 후 권한 허용: **Android 11 (LineageOS 18.1)은 위치(GPS)를 켜야 BLE 스캔이 됩니다**
- [ ] **Bluetooth HID 키보드 동작 테스트** (이 작업의 목표!)
- [ ] 상태가 괜찮으면 TWRP > Backup으로 시스템 백업 한 번 떠 두기

## 문제 해결 (FAQ)

**adb devices 에 아무것도 안 보임**
- 폰: 개발자 옵션 > USB 디버깅 ON / 케이블을 데이터 전송되는 것으로 바꾸기 / USB 허브 빼고 직결
- PC: 삼성 USB 드라이버 설치 (<https://developer.samsung.com/android-usb-driver>) 후 재부팅
- `adb kill-server` 후 다시 `adb devices`

**기기가 `unauthorized`**
- 폰 화면의 `USB 디버깅 허용` 창에서 `허용`(항상 허용 체크). 창이 안 보이면 케이블을 다시 꽂기.

**Odin에 COM 포트가 안 뜸**
- 삼성 USB 드라이버 설치, 케이블 교체, 다른 USB 포트(특히 USB 2.0) 시도. 다운로드 모드에서 다시 연결.

**Odin FAIL! / 다운로드 모드에 `RMM STATE : Prenormal` / `KG State : Prenormal`, OEM 잠금 해제 토글이 없음**
- 삼성의 도난 방지 잠금(RMM/KG) 상태입니다. 다운로드 모드에서 `Only official released binaries are allowed to be flashed` 가 뜨면 커스텀 바이너리를 막은 것.
- 보통 순정 펌웨어로 되돌린 뒤 **SIM 넣고 네트워크 연결 상태로 7일(168시간) 재부팅 없이** 두면 풀립니다. 해결되지 않으면 XDA 스레드의 최신 안내를 확인하세요. (S7은 이 잠금이 없는 경우가 대부분입니다)

**TWRP가 다시 순정 리커버리로 바뀜**
- Odin의 `Auto Reboot` 가 꺼져 있었는지 확인. PASS 직후 `볼륨↑ + 홈 + 전원` 타이밍으로 TWRP로 바로 진입해야 합니다.

**TWRP에서 "Failed to mount /data" / 비밀번호 입력 창**
- Format Data가 안 된 상태입니다. Wipe > Format Data (`yes`) 후 다시.

**첫 부팅 무한 로딩 / TWRP로 다시 떨어짐**
- TWRP > Wipe > Format Data → 6~7) 다시. GApps 버전(Android 10/11)이 LineageOS와 맞는지 확인.
- LineageOS를 먼저 부팅한 뒤 GApps를 올리면 오류 → 포맷 후 LineageOS → GApps 순서로 다시.

**GApps 없이 부팅한 뒤 구글 앱이 필요해짐**
- 다시 Format Data 후 LineageOS → GApps 순서로 설치 (기존 데이터 삭제).

**부팅 불가(벽돌)로 보임**
- 다운로드 모드가 들어가면 Odin으로 **SM-G930S 순정 펌웨어**를 복구할 수 있습니다 (SamMobile: <https://www.sammobile.com/samsung/Galaxy-S7/firmware/SM-G930S/SKC/>). 순정 펌웨어 파일을 BL/AP/CP/CSC 칸에 각각 넣고 Start.
- 다운로드 모드도 안 되면 삼성 서비스센터에 문의하세요.

**사전 백업 중 폴더가 없거나 실패**
- 없는 폴더는 "없음 (건너뜀)"으로 표시됩니다. `adb pull` 실패 시 케이블/저장공간을 확인하고 다시 실행하거나 PC에서 직접 복사하세요.

## 검증 범위

- PowerShell 문법: `tree-sitter-powershell` 파서로 오류 0건 확인 (UTF-8 BOM, CRLF 저장)
- 인코딩: 스크립트는 UTF-8 BOM (Windows PowerShell 5.1 에서 한글 깨짐 방지), `run.bat` 은 ASCII + `chcp 65001`
- **실제 Windows PC + Galaxy S7(SM-G930S) 실기기 테스트는 하지 못했습니다.** 첫 실행에서 문구·경로가 이상하거나 명령이 실패하면 저장소 이슈로 알려 주세요.

## 면책

이 스크립트와 문서는 있는 그대로(as-is) 제공됩니다. 커스텀 ROM 설치 과정의 데이터 손실·Knox 해제·기기 고장·벽돌 등 모든 결과의 책임은 사용자 본인에게 있습니다. 반드시 사전 백업 후 진행하세요.
