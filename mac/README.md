# mac/ — 맥북(Claude Code) ↔ Slack 원격 제어 · Teams 웹훅 로그 전송 단축키 스크립트

갤럭시 S7의 **MacBLE**(BLE HID 키보드)이 슬랙 `#claude-remote`에 온 메시지를 맥북에 타이핑하는 구성에서,
**맥북 쪽에서 하는 일**을 단축키로 묶은 스크립트입니다 — Slack 로그 전송 **⌃⌥E**, Claude 재개 **⌃⌥Z**, 선택으로 Teams 웹훅 로그 전송 **⌃⌥T**.

| 단축키 | 이름 | 하는 일 |
|---|---|---|
| **⌃⌥E** (`Ctrl+Option+E`) | Claude 로그 보내기 | 맥북에서 Claude Code의 **가장 최근 세션 로그**를 읽어 마지막 응답을 슬랙 `#claude-remote`로 보낸다. 터미널 전환 없음. |
| **⌃⌥T** (`Ctrl+Option+T`, 선택) | Claude 로그 보내기 (Teams) | 최신 세션 로그의 마지막 응답을 **Teams 웹훅(Adaptive Card)** 으로 보낸다. (`send-claude-log-teams.sh`, 웹훅 URL 은 `~/.macble/teams.env`) |
| **⌃⌥Z** (`Ctrl+Option+Z`) | Claude 재개 | Terminal 새 창을 열어 직전 세션을 `claude --continue` 로 이어서 띄운다. |

> **v0.2.9 부터 `!log` 단축키는 ⌃⌥E (`Ctrl+Option+E`) 입니다.** v0.2.8 에서 잠시 ⌃⇧E(`Ctrl+Shift+E`)였다가 v0.2.9 에서 맥북 Shortcuts 단축어 키(⌃⌥E)에 맞춰 ⌃⌥E 로 되돌렸습니다. 앱(MacBLE v0.2.9)도 `!log` 에 ⌃⌥E 를, `!wake` 에 Left Shift 단독을 보냅니다.

```
[폰 슬랙 #claude-remote] ──► S7 MacBLE (BLE HID 키보드) ──► 맥북의 Claude Code 터미널
                                                               │
             ┌─────────────────────────────────────────────────┴──────────────┐
             │ ⌃⌥E : send-claude-log.sh ─► ~/.claude/projects/**/*.jsonl 최신  │
             │       ─► 마지막 어시스턴트 응답 4,000자 안팎 ─► Slack chat.postMessage │
             │ ⌃⌥T : send-claude-log-teams.sh ─► 같은 로그 ─► Teams 웹훅 카드  │
             │ ⌃⌥Z : continue-claude.sh ─► Terminal 새 창에서 claude --continue    │
             └────────────────────────────────────────────────────────────────┘
```

- 앱에서 Slack 메시지가 정확히 `!log` 이면 ⌃⌥E, `!teams`(앞뒤 공백 허용·대소문자 무시)이면 ⌃⌥T(v0.3.1), `!cont` 이면 ⌃⌥Z, `!wake`(앞뒤 공백 허용·대소문자 무시)이면 **Left Shift 단독 1회 press→release** 를 발사합니다(MacBLE **v0.3.1** — `SlackCommands.kt`). ⌃⌥E 는 v0.2.7 과 v0.2.9 이후 기준입니다(v0.2.8 은 ⌃⇧E). `!wake` 는 문자·Enter 를 입력하지 않고 macOS 화면 보호기 idle 타이머만 리셋합니다. 명령 텍스트는 타이핑하지 않으며, 현재 HID 모드(BLE/Classic)의 `sendShortcut` 으로 보냅니다.
- `#claude-remote`(채널 ID `C0CVBMWSUKV`)는 이미 비공개 채널이고, 봇 `claude-bt`에 `chat:write` 권한이 있는 구성입니다.
- 로그 메시지는 봇이 보내므로 `bot_id` 가 붙습니다. MacBLE **v0.2.6** 부터는 **우리 봇 메시지도 HID 로 입력**되며(`SlackMessageFilter.kt`), 맥북 Slack 창이 앞에 있을 때 그 글이 되돌아와 생기는 자기 에코 루프는 `SlackEchoGuard.kt`(6초 창)가 막습니다.

## 파일 목록

| 파일 | 설명 |
|---|---|
| `send-claude-log.sh` | 최신 Claude Code 로그 → 마지막 어시스턴트 응답 → Slack `chat.postMessage` (curl) |
| `send-claude-log-teams.sh` | 최신 Claude Code 로그 → 마지막 어시스턴트 응답 → Teams 웹훅(Adaptive Card JSON, curl) |
| `continue-claude.sh` | Terminal 새 창을 열어 최신 세션의 작업 폴더에서 `claude --continue` 실행 |
| `claude_logs.py` | 로그 선택·JSONL 파싱·잘라내기·mrkdwn 이스케이프 (jq 없이 python3만 사용) |
| `install-shortcuts.sh` | 준비물 확인, `~/.macble/slack.env` 템플릿(600), Shortcuts GUI 등록 안내 출력 |
| `install-teams-log.sh` | 한 줄 설치: `~/.macble/` 로 `claude_logs.py`·`send-claude-log-teams.sh` 내려받기, `teams.env` 템플릿(600), Shortcuts 등록 안내 |
| `tests/run-tests.sh` | 로컬 테스트 (fixture 로 파싱/잘라내기/가짜 curl·osascript 검증) |
| `README.md` | 이 문서 |

## 준비물

- 맥북 (macOS 12 Monterey 이상 권장 — Shortcuts 앱의 키보드 단축키·"Run Shell Script" 액션 사용)
- `python3` (터미널에서 `python3 --version`. 없으면 `xcode-select --install` 로 Command Line Tools 설치)
- `curl` (macOS 기본 포함)
- **Slack 봇 토큰**: 봇 `claude-bt`의 **Bot User OAuth Token (`xoxb-…`)** 하나.
  - Pickle 폰 금고의 **`SLACK_CLAUDE_BT_BOT_TOKEN`** 값입니다(앱 관리: <https://api.slack.com/apps/A0D03PGAXKL>).
  - ⚠️ App-Level Token(`xapp-…`, 금고 `SLACK_CLAUDE_BT_APP_TOKEN`)은 **S7 MacBLE 앱의 Socket Mode 용**이라 맥북 스크립트에는 필요 없습니다.
  - 봇 `claude-bt`가 `#claude-remote`에 초대돼 있어야 합니다(이미 초대됨).

## 설치 순서

### 1) 저장소 받기

```bash
git clone https://github.com/hoonyplus/mac-android-bluetooth.git ~/mac-android-bluetooth
```

(이미 다른 곳에 받아 두었으면 그 경로 그대로 쓰면 됩니다. 아래 예시는 `~/mac-android-bluetooth` 기준.)

### 2) 토큰 저장 — `~/.macble/slack.env` (권한 600)

`install-shortcuts.sh` 가 템플릿을 만들어 주지만, 직접 만들어도 됩니다:

```bash
mkdir -p ~/.macble && chmod 700 ~/.macble
umask 077
printf 'MACBLE_SLACK_TOKEN=xoxb-여기에_봇토큰\n' > ~/.macble/slack.env
chmod 600 ~/.macble/slack.env
```

- 파일 내용은 딱 한 줄(`MACBLE_SLACK_TOKEN=xoxb-...`). 채널을 바꾸고 싶으면 `MACBLE_SLACK_CHANNEL=...` 줄 추가(기본 `C0CVBMWSUKV`).
- **이 파일은 저장소 밖(`~/`)에 있고 절대 커밋하지 마세요.** 토큰을 단축어 스크립트 본문에 직접 붙여 넣지 말고 이 파일로만 두세요.
- 권한이 열려 있으면 스크립트가 실행 때 `chmod 600` 으로 조입니다.

### 3) 설치 도우미 실행

```bash
bash ~/mac-android-bluetooth/mac/install-shortcuts.sh
```

이 스크립트가 하는 일:

1. `python3`·`curl` 확인, 스크립트 실행 권한 부여
2. `~/.macble`(700)·`~/.macble/slack.env` 템플릿(600) 준비
3. 최신 Claude 로그 미리보기 출력 (전송 안 함)
4. Shortcuts 앱에 붙여 넣을 **Run Shell Script 한 줄**을 실제 절대경로로 출력
5. Shortcuts 앱 열기 (`--no-open` 으로 끌 수 있음)

### 4) Shortcuts 앱에 단축어 2개 등록 (GUI)

> **왜 `.shortcut` 파일을 저장소에 넣어 자동 등록하지 않나?**
> macOS의 `shortcuts` 명령줄 도구는 `list / run / view / sign` 만 제공하고 **단축어를 만들어 들여오는(import) 명령이 없습니다**(Apple: "To create or edit a shortcut, use the Shortcuts application"). 공유용 `.shortcut` 파일은 Apple 서명(`shortcuts sign --mode anyone`, Apple에 검증 요청)이 있어야 가져올 수 있어, 이 저장소처럼 스크립트로 파일을 만들어 커밋해 자동 등록하는 방법은 현실적이지 않습니다. 그래서 내장 Shortcuts 앱에서 **"Run Shell Script" 액션 + 키보드 단축키**로 등록하는 방식을 씁니다.

Shortcuts(단축어) 앱을 연 뒤:

0. **스크립트 실행 허용 켜기**: 메뉴 막대 `Shortcuts → Settings… (⌘,)` (한글 UI: `단축어 → 설정…`) → `Advanced`(고급) → **`Allow Running Scripts`**(스크립트 실행 허용)를 **켠다**.
   꺼져 있으면 `Run Shell Script` 액션을 추가·실행할 수 없습니다.

1. **`Claude 로그 보내기` 단축어**
   1. 왼쪽 위 **`+`** 로 새 단축어 만들기 → 이름을 `Claude 로그 보내기` 로 변경.
   2. 오른쪽 검색창에서 **`Run Shell Script`** 를 찾아 더블클릭(또는 드래그)해서 추가.
   3. 스크립트 칸에 아래 한 줄을 **그대로** 붙여넣기 (경로는 `install-shortcuts.sh` 가 출력한 값; 저장소를 받은 위치에 맞게):
      ```bash
      /bin/bash "$HOME/mac-android-bluetooth/mac/send-claude-log.sh"
      ```
      > `$HOME` 이 안 먹는 경우에는 절대경로로: `/bin/bash "/Users/<맥북사용자>/mac-android-bluetooth/mac/send-claude-log.sh"`
   4. `Input From` 등 다른 칸은 그대로 둡니다(입력 없음). Shell 칸도 기본값 그대로면 됩니다(스크립트가 `/bin/bash` 로 실행됨).
   5. 오른쪽 위 **`ⓘ`(Shortcut Details)** → **`Add Keyboard Shortcut`** → 키보드로 **⌃⌥E** (`Ctrl`+`Option`+`E`) 를 누릅니다. 칸에 `⌃⌥E` 가 찍히면 완료.

2. **`Claude 재개` 단축어**
   1. **`+`** 로 새 단축어 → 이름 `Claude 재개`.
   2. **`Run Shell Script`** 추가 → 스크립트 칸에:
      ```bash
      /bin/bash "$HOME/mac-android-bluetooth/mac/continue-claude.sh"
      ```
   3. **`ⓘ`** → **`Add Keyboard Shortcut`** → **⌃⌥Z** (`Ctrl`+`Option`+`Z`) 를 누릅니다.

3. Shortcuts 목록에서 두 단축어 옆에 각각 `⌃⌥E`, `⌃⌥Z` 가 보이면 끝입니다.

> Shortcuts의 Run Shell Script 는 로그인 셸이 아니라 PATH 가 짧은 환경에서 돌기 때문에, 스크립트들이 `$HOME`·절대경로와 흔한 `claude` 설치 경로(`~/.local/bin`, `~/.npm-global/bin`, `/opt/homebrew/bin`, `/usr/local/bin`)를 직접 잡도록 되어 있습니다.

## 두 단축키가 실제로 하는 일

### ⌃⌥E — `send-claude-log.sh`

1. **로그 선택** — `~/.claude/projects` 아래(하위 폴더 포함)에서 **가장 최근에 수정된 `.jsonl`** 을 고릅니다. `…/subagents/agent-*.jsonl` 같은 서브에이전트 파일은 제외하고, 그것밖에 없을 때만 씁니다. (`CLAUDE_CONFIG_DIR` 을 쓰면 그 아래 `projects`.) 인자로 파일 하나를 지정할 수도 있습니다: `send-claude-log.sh --file <path.jsonl>`.
2. **응답 추출** — 파일 끝에서부터 거꾸로 훑어 `type == "assistant"` 줄의 `message.content` 블록 중 **마지막 비어 있지 않은 `"text"` 블록**을 뽑습니다. 최신 줄이 `tool_use`/`thinking` 이거나 `isSidechain: true` 이면 건너뛰고, 깨진 JSON 줄도 무시합니다. 파일 끝 512KB만 먼저 보고, 없으면 전체를 다시 봅니다.
3. **잘라내기** — 헤더 한 줄 `[claude log] <프로젝트 폴더명> · <MM-DD HH:MM>` 을 붙이고, 본문이 길면 **앞을 버리고 뒤쪽만** 남깁니다 (기본 3,800자, 전체 4,000자 안팎): `… (앞 N자 생략, 마지막 M자)`.
4. **Slack mrkdwn 이스케이프** — `&`, `<`, `>` 를 `&amp;`, `&lt;`, `&gt;` 로 바꿔 `<@U…>`·`<!channel>` 같은 멘션이나 링크로 해석되지 않게 합니다.
5. **전송** — `curl` 로 `https://slack.com/api/chat.postMessage` POST:
   - `channel=C0CVBMWSUKV` (`#claude-remote`), `text=...`, `unfurl_links=false`, `unfurl_media=false`.
   - 토큰은 **`curl -K -`(표준입력)** 으로 넘겨 `ps` 명령줄에 보이지 않게 합니다.
   - 응답 JSON의 `"ok": true` 를 확인하고, 실패하면 `"error"` 이름을 알려 줍니다.
6. **기록/알림** — 성공·실패 한 줄을 `~/.macble/send-claude-log.log` 에 남기고, 실패하면 macOS 알림(`display notification`)을 띄웁니다(Shortcuts 에서는 stderr 가 안 보이므로). `MACBLE_NO_NOTIFY=1` 로 끌 수 있음.

### ⌃⌥Z — `continue-claude.sh`

1. **작업 폴더 결정** — `--dir PATH` → `MACBLE_CONTINUE_DIR` → **가장 최근 세션 로그에 기록된 `cwd`** → `$HOME` 순서.
   (`claude --continue` 는 현재 폴더의 최근 세션을 잇기 때문에, 최근 세션이 열렸던 폴더로 들어가야 이어집니다.)
2. **Terminal 실행** — `osascript` 로 Terminal 앱에 `do script` 를 보내 **새 창**에서 실행:
   ```bash
   cd '<작업 폴더>' && export PATH="$HOME/.local/bin:$HOME/.npm-global/bin:/opt/homebrew/bin:/usr/local/bin:$PATH"; claude --continue
   ```
   명령은 AppleScript의 `argv` 로 넘겨 경로에 공백·작은따옴표가 있어도 깨지지 않습니다.
3. 첫 실행 때 macOS가 **"Shortcuts 이(가) Terminal을(를) 제어하려고 합니다"** 를 물으면 **허용**하세요. 이미 거부했다면: 시스템 설정 → 개인정보 보호 및 보안 → **자동화** → `Shortcuts`(또는 실행 주체)의 `Terminal` 을 켜세요.
4. 성공·실패는 `~/.macble/continue-claude.log` 에 남습니다.

## Teams 웹훅으로 보내기 (선택)

같은 Claude 로그를 Slack 대신(또는 함께) **Teams 채널**로 보내는 변형입니다.
Teams 채널의 Power Automate Workflows 웹훅(또는 일반 Incoming Webhook) URL 하나만 있으면 됩니다.

### 설치 (맥북 터미널에 한 줄)

```bash
curl -fsSL https://raw.githubusercontent.com/hoonyplus/mac-android-bluetooth/main/mac/install-teams-log.sh | bash
```

이 스크립트가 하는 일: `~/.macble`(700) 준비 → `claude_logs.py`·`send-claude-log-teams.sh` 를
`~/.macble/` 로 내려받기 → `~/.macble/teams.env` 템플릿(600) 생성(이미 있으면 덮어쓰지 않음) →
최신 로그로 `--dry-run` 점검 → Shortcuts 앱 등록 안내 출력.

### 웹훅 URL 저장 — `~/.macble/teams.env` (권한 600)

웹훅 URL 을 클립보드에 복사한 뒤 한 줄 실행(URL 은 화면·히스토리에 남지 않게 `pbpaste` 사용):

```bash
(umask 077; printf 'MACBLE_TEAMS_WEBHOOK_URL=%s\n' "$(pbpaste | tr -d '\r\n')" > "$HOME/.macble/teams.env"; chmod 600 "$HOME/.macble/teams.env")
```

- **웹훅 URL(특히 `sig=` 쿼리)은 공개 저장소·채팅·커밋 메시지 어디에도 남기지 마세요.** 이 파일은 저장소 밖(`~/`)에 있고 `.gitignore`(`mac/*.env`) 대상입니다.
- 스크립트는 URL 을 `curl -K -`(stdin) 로만 넘기고, 실패 로그·오류 문구에서는 URL·호스트·`sig` 값을 마스킹합니다.

### Shortcuts 앱 등록

설치 스크립트가 출력하는 순서대로: Shortcuts 앱 → 설정(⌘,) → Advanced → `Allow Running Scripts` 켜기 →
새 단축어 → `Run Shell Script` 추가 → 스크립트 칸에 한 줄:

```bash
/bin/bash "$HOME/.macble/send-claude-log-teams.sh"
```

→ ⓘ → `Add Keyboard Shortcut` (예: ⌃⌥T, ⌃⌥E 는 Slack 로그용으로 이미 사용).

### 직접 실행 / 미리보기

```bash
# 보내지 않고 Adaptive Card JSON 만 미리보기 (URL 없어도 됨)
bash ~/.macble/send-claude-log-teams.sh --dry-run

# 실제로 한 번 보내 보기
bash ~/.macble/send-claude-log-teams.sh
```

보내는 JSON 은 Teams Power Automate Workflows 호환 `{"type":"message","attachments":[{"contentType":"application/vnd.microsoft.card.adaptive","content":{...AdaptiveCard 1.2, TextBlock wrap:true...}}]}` 입니다. 본문은 Slack 용 이스케이프를 되돌려 원래 글자 그대로 담습니다. 옵션·환경변수(`MACBLE_TEAMS_WEBHOOK_URL`, `MACBLE_TEAMS_ENV`, `MACBLE_MAX_CHARS`, `MACBLE_CLAUDE_PROJECTS_DIR`, `MACBLE_STATE_DIR`, `MACBLE_NO_NOTIFY=1`, `MACBLE_TEST_CURL`)는 `bash ~/.macble/send-claude-log-teams.sh --help` 참고.

## 테스트 방법

```bash
cd ~/mac-android-bluetooth

# 1) 자동 테스트 (fixture 로 파싱·잘라내기·가짜 curl/osascript 검증) — Linux/macOS 공통
bash mac/tests/run-tests.sh

# 2) 실제 전송 없이 메시지 미리보기 (토큰 없어도 됨)
bash mac/send-claude-log.sh --dry-run

# 3) 실제로 슬랙 #claude-remote 로 한 번 보내 보기
bash mac/send-claude-log.sh

# 4) Terminal에서 열릴 명령만 확인 (실행 안 함)
bash mac/continue-claude.sh --print

# 5) 실제로 Terminal 새 창에서 claude --continue 실행
bash mac/continue-claude.sh
```

그다음 맥북 아무 창에서나 **⌃⌥E** → 슬랙 `#claude-remote`에 `[claude log] …` 메시지가 뜨는지,
**⌃⌥Z** → Terminal 새 창에 Claude가 뜨는지 확인하면 됩니다.

Teams 쪽은 `bash mac/send-claude-log-teams.sh --dry-run` 으로 카드 JSON 을 미리 보고,
실제 전송은 `bash ~/.macble/send-claude-log-teams.sh` 로 한 번 확인하세요.

## 문제해결

| 증상 | 원인 / 해결 |
|---|---|
| ⌃⌥E 를 눌러도 아무 일도 없음 | Shortcuts 앱을 한 번 열어 단축어·키 조합이 보이는지 확인. `Settings → Advanced → Allow Running Scripts` 가 켜져 있는지 확인. Shortcuts 앱에 키 조합이 두 개 다 보이면 앱을 백그라운드에 둔 채 다시 시도. 안 되면 아래 **skhd 대안**. |
| 알림: `Slack 토큰이 없습니다` | `~/.macble/slack.env` 에 `MACBLE_SLACK_TOKEN=xoxb-...` 한 줄이 있는지, 권한 600인지 확인. |
| 알림: `토큰 형식이 아닙니다` | `xapp-…`(App-Level Token)이나 `xoxp-…` 가 아니라 **봇 토큰 `xoxb-…`** 인지 확인. |
| Slack 오류 `not_in_channel` | 봇 `claude-bt`가 `#claude-remote`에 없음 → 슬랙 채널에서 `/invite @claude-bt`. |
| Slack 오류 `invalid_auth` / `token_revoked` | 봇 토큰이 바뀌었는지 확인해 `~/.macble/slack.env` 갱신. |
| `Claude Code 로그 폴더가 없습니다` | 아직 `claude` 를 실행한 적이 없거나 로그 위치가 다름. `ls ~/.claude/projects` 확인. 위치가 다르면 `MACBLE_CLAUDE_PROJECTS_DIR` 로 지정. |
| `claude: command not found` (Terminal 창) | claude 설치 경로를 확인해 `~/.macble/slack.env` 에 `MACBLE_CLAUDE_CMD=/절대경로/claude --continue` 로 지정. |
| ⌃⌥Z 에서 Terminal 제어 권한 오류 | 시스템 설정 → 개인정보 보호 및 보안 → 자동화 → Shortcuts → Terminal 켜기. |
| 자세한 원인 | `~/.macble/send-claude-log.log`, `~/.macble/continue-claude.log` 마지막 줄 확인. |

## 대안: `skhd` (Homebrew) — Shortcuts 단축키가 안 먹을 때

`bash mac/install-shortcuts.sh --skhd` 는 `brew install skhd` 를 하고 `~/.config/skhd/skhdrc` 에 아래 블록을 넣습니다(기존 설정 유지, 재실행 시 블록만 교체):

```
# >>> macble claude shortcuts >>>
ctrl + alt - e : '/Users/<you>/mac-android-bluetooth/mac/send-claude-log.sh'
ctrl + alt - z : '/Users/<you>/mac-android-bluetooth/mac/continue-claude.sh'
# <<< macble claude shortcuts <<<
```

```bash
brew install skhd
brew services start skhd
# 첫 실행 시: 시스템 설정 → 개인정보 보호 및 보안 → 입력 모니터링/손쉬운 사용 에서 skhd 허용
```

직접 설정할 때는 위 두 줄을 `~/.config/skhd/skhdrc` 에 넣고 `skhd` 를 재시작하면 됩니다. (Shortcuts 등록 없이도 동작.)

## 보안 주의

- **토큰을 저장소·채팅·스크린샷에 남기지 마세요.** 토큰은 `~/.macble/slack.env` (권한 600)에만 두고, `.gitignore` 에도 `mac/*.env` 를 추가해 두었습니다.
- 토큰은 `curl -K -`(stdin)로 넘겨 프로세스 목록(`ps`)에 노출되지 않게 했습니다.
- `#claude-remote` 는 비공개 채널이지만, **로그에는 코드 조각·파일 경로·민감정보가 들어갈 수 있습니다**. 회사(현대자동차) 맥북에서 사내 코드·로그가 개인 슬랙 워크스페이스(POC)로 나가면 DLP/보안 정책에 걸릴 수 있으니, **허용된 범위·개인 테스트에서만** 사용하세요.
- 서브에이전트(`subagents/`) 로그는 기본 제외합니다.
- 로그 본문은 4,000자 안팎(뒤쪽 보존)으로 잘려 나갑니다.

## 검증 범위 (솔직한 메모)

이 저장소의 `mac/` 스크립트는 Linux 작업 환경에서 작성했습니다. 확인한 것:

- 모든 `.sh` 파일 `bash -n` 문법 검사 통과 (macOS 기본 `/bin/bash` 3.2 에서도 돌도록 `mapfile`·연관배열 같은 신문법은 쓰지 않음).
- `bash mac/tests/run-tests.sh` **120개 항목 통과** — fixture JSONL 로 최신 파일 선택(subagents 제외), 마지막 텍스트 블록 추출(tool_use·thinking·sidechain 건너뜀), 4,000자 안팎 잘라내기, Slack mrkdwn 이스케이프, 응답 없는 세션, 깨진 줄, 토큰 없음/형식 오류 안내, 가짜 curl 성공(`ok:true`)/실패(`ok:false`), 가짜 osascript 로 `continue-claude.sh` 의 argv·stdin·작업 폴더 선택·인용 처리, `install-shortcuts.sh` 출력·권한 600. Teams 쪽은 `send-claude-log-teams.sh --dry-run` Adaptive Card 구조·이스케이프 되돌리기·`--max-chars`, URL 검증(`https://`·공백)과 `teams.env` 600 자동 보정, 가짜 curl 로 URL 이 argv 가 아닌 stdin(`url = …`) 으로만 전달됨·성공 `OK http=200`·HTTP 500/curl 실패 시 URL·호스트·`sig` 마스킹, `install-teams-log.sh` 의 비macOS 거부·파일 내려받기(가짜 curl)·권한 700/600·기존 `teams.env` 보존·로그 폴더 없음/다운로드 실패 처리.
- 실제 Slack API·Teams 웹훅으로는 **보내 보지 않았습니다**(테스트는 가짜 curl, 실제 웹훅 URL 없음).

**macOS 실기기 미검증 항목** (맥북에서 첫 실행 때 확인 필요):

- Shortcuts 앱의 `Run Shell Script` + `Add Keyboard Shortcut`(⌃⌥E / ⌃⌥Z, Teams 는 예: ⌃⌥T) 실제 동작
- `osascript` → Terminal `do script`, macOS 자동화 권한 프롬프트
- `shortcuts` CLI 는 서명·실행용으로만 쓰이며 이 구성에서는 호출하지 않음
- `skhd` 설정 파일 실제 동작
- Teams 웹훅 실제 전송(Power Automate Workflows 카드 렌더링)과 `curl | bash` 한 줄 설치 실기기 확인

## 앱 쪽 (구현됨)

이 폴더는 맥북 쪽만 다룹니다. MacBLE 앱(v0.2.6~v0.3.1)에서 슬랙 한 줄로 끝까지 연결됩니다:

- `#claude-remote` 에 **`!log`** 메시지 → ⌃⌥E 단축키를 발사 (Slack 로그 전송, v0.2.9 에서 ⌃⌥E 원복 — v0.2.8 은 ⌃⇧E)
- **`!teams`** 메시지 → ⌃⌥T 단축키를 발사 (Teams 웹훅 로그 전송 `send-claude-log-teams.sh`, 앞뒤 공백 허용·대소문자 무시, v0.3.1)
- **`!wake`** 메시지 → Left Shift 단독 1회를 발사 (문자·Enter 입력 없음, 화면 보호기 idle 타이머 리셋, v0.2.9)
- **`!cont`** 메시지 → ⌃⌥Z 단축키를 발사 (`claude --continue` 재개)
