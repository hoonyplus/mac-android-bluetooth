#!/bin/bash
# install-teams-log.sh — MacBLE Claude 로그 → Teams 웹훅 한 줄 설치 도우미 (macOS)
#
# 사용법 (한 줄 설치):
#   curl -fsSL https://raw.githubusercontent.com/hoonyplus/mac-android-bluetooth/main/mac/install-teams-log.sh | bash
#
# 하는 일
#   1) macOS·python3·curl 확인
#   2) ~/.macble (700) 준비
#   3) 저장소의 mac/claude_logs.py 와 mac/send-claude-log-teams.sh 를 ~/.macble/ 로 내려받는다
#   4) ~/.macble/teams.env 템플릿(600) 생성 — 이미 있으면 절대 덮어쓰지 않는다
#   5) 최신 Claude 로그로 --dry-run 점검 (실패해도 설치 자체는 계속)
#   6) 웹훅 URL 저장 명령·Shortcuts 앱 등록 순서를 출력하고 Shortcuts 앱을 연다
#
# 옵션:
#   --no-open   Shortcuts 앱을 자동으로 열지 않는다
#   -h, --help  이 도움말
#
# 환경변수 (테스트용):
#   MACBLE_ALLOW_NON_MAC=1        macOS 가 아닌 곳에서도 실행 (문법·로직 점검용)
#   MACBLE_TEAMS_RAW_BASE=...     내려받을 폴더 URL 변경 (기본 GitHub raw 의 mac/ 폴더)
#   MACBLE_TEAMS_ENV=...          teams.env 경로 변경 (기본 ~/.macble/teams.env)
#   MACBLE_CLAUDE_PROJECTS_DIR=... 점검할 Claude 로그 폴더 변경
set -euo pipefail

RAW_BASE="${MACBLE_TEAMS_RAW_BASE:-https://raw.githubusercontent.com/hoonyplus/mac-android-bluetooth/main/mac}"
OPEN_SHORTCUTS=1

say() { printf '%s\n' "$*"; }

usage() {
  cat <<'EOF'
사용법: install-teams-log.sh [--no-open]

  --no-open   Shortcuts 앱을 자동으로 열지 않는다
  -h, --help  이 도움말

한 줄 설치:
  curl -fsSL https://raw.githubusercontent.com/hoonyplus/mac-android-bluetooth/main/mac/install-teams-log.sh | bash
EOF
}

while [ $# -gt 0 ]; do
  case "$1" in
    --no-open) OPEN_SHORTCUTS=0 ;;
    -h|--help) usage; exit 0 ;;
    *) echo "install-teams-log: 알 수 없는 옵션: $1" >&2; usage >&2; exit 2 ;;
  esac
  shift
done

if [ "$(uname -s)" != "Darwin" ] && [ -z "${MACBLE_ALLOW_NON_MAC:-}" ]; then
  cat >&2 <<'EOF'
이 스크립트는 macOS 전용입니다 (Shortcuts 앱·open 명령 사용).
맥북에서 실행하세요:
  curl -fsSL https://raw.githubusercontent.com/hoonyplus/mac-android-bluetooth/main/mac/install-teams-log.sh | bash
EOF
  exit 1
fi

# ---------------------------------------------------------------------------
# 1) 필수 도구
# ---------------------------------------------------------------------------

PY="$(command -v python3 2>/dev/null || true)"
if [ -z "$PY" ] && [ -x /usr/bin/python3 ]; then
  PY=/usr/bin/python3
fi
if [ -z "$PY" ]; then
  echo "python3 가 없습니다. 'xcode-select --install' 로 Command Line Tools 를 설치하세요." >&2
  exit 1
fi
if ! command -v curl >/dev/null 2>&1; then
  echo "curl 이 없습니다 (보통 macOS 에 기본 포함)." >&2
  exit 1
fi

# ---------------------------------------------------------------------------
# 2) ~/.macble 준비 (700) + 스크립트 내려받기
# ---------------------------------------------------------------------------

BIN_DIR="$HOME/.macble"
ENV_FILE="${MACBLE_TEAMS_ENV:-$BIN_DIR/teams.env}"
PROJECTS_DIR="${MACBLE_CLAUDE_PROJECTS_DIR:-${CLAUDE_CONFIG_DIR:-$HOME/.claude}/projects}"

umask 077
mkdir -p "$BIN_DIR"
chmod 700 "$BIN_DIR" 2>/dev/null || true
mkdir -p "$(dirname "$ENV_FILE")"
chmod 700 "$(dirname "$ENV_FILE")" 2>/dev/null || true

DL_DIR="$BIN_DIR/.download.$$"
mkdir -p "$DL_DIR"
cleanup() { rm -rf "$DL_DIR"; }
trap cleanup EXIT

download() { # name -> $DL_DIR/name
  local name="$1" url="$RAW_BASE/$1" dest="$DL_DIR/$1"
  # stdin 은 파이프로 들어온 설치 스크립트 원문이므로 curl 에 물려주지 않는다.
  if ! curl -fsSL --max-time 30 "$url" -o "$dest" </dev/null; then
    return 1
  fi
  [ -s "$dest" ]
}

say ""
say "MacBLE Claude 로그 → Teams 웹훅 설치"
say "  내려받는 곳: $RAW_BASE"

if ! download claude_logs.py || ! download send-claude-log-teams.sh; then
  echo "! 내려받지 못했습니다: $RAW_BASE (네트워크 연결 또는 저장소 주소를 확인하세요)" >&2
  exit 1
fi
if ! bash -n "$DL_DIR/send-claude-log-teams.sh" 2>"$DL_DIR/syntax.err"; then
  echo "! 내려받은 send-claude-log-teams.sh 의 문법이 이상합니다:" >&2
  cat "$DL_DIR/syntax.err" >&2
  exit 1
fi
if ! "$PY" -c 'import sys; compile(open(sys.argv[1], encoding="utf-8").read(), sys.argv[1], "exec")' "$DL_DIR/claude_logs.py" 2>"$DL_DIR/syntax.err"; then
  echo "! 내려받은 claude_logs.py 를 읽을 수 없습니다:" >&2
  cat "$DL_DIR/syntax.err" >&2
  exit 1
fi

mv -f "$DL_DIR/claude_logs.py" "$BIN_DIR/claude_logs.py"
chmod 755 "$BIN_DIR/claude_logs.py" 2>/dev/null || true
mv -f "$DL_DIR/send-claude-log-teams.sh" "$BIN_DIR/send-claude-log-teams.sh"
chmod 755 "$BIN_DIR/send-claude-log-teams.sh" 2>/dev/null || true

say "✓ $BIN_DIR/claude_logs.py"
say "✓ $BIN_DIR/send-claude-log-teams.sh (실행 권한 +x)"

# ---------------------------------------------------------------------------
# 3) ~/.macble/teams.env 템플릿 (600) — 있으면 덮어쓰지 않는다
# ---------------------------------------------------------------------------

if [ -f "$ENV_FILE" ]; then
  chmod 600 "$ENV_FILE" 2>/dev/null || true
  say "✓ $ENV_FILE 있음 (권한 600 확인 — 내용은 덮어쓰지 않음)"
else
  cat > "$ENV_FILE" <<'EOF'
# MacBLE Claude 로그 → Teams 웹훅 설정 (절대 깃허브·채팅에 올리지 마세요)
# Teams 채널의 Power Automate Workflows 웹훅 URL(https://...)을 아래에 넣으세요.
MACBLE_TEAMS_WEBHOOK_URL=
EOF
  chmod 600 "$ENV_FILE" 2>/dev/null || true
  say "✓ $ENV_FILE 템플릿 생성 (권한 600)"
fi

URL_VALUE="$(sed -n 's/^[[:space:]]*MACBLE_TEAMS_WEBHOOK_URL[[:space:]]*=[[:space:]]*//p' "$ENV_FILE" 2>/dev/null | tail -n 1 | tr -d '\r' || true)"
case "$URL_VALUE" in
  https://?*) say "✓ 웹훅 URL 모양 확인됨 (https://…, 내용은 표시하지 않음)" ;;
  *) say "! 아직 웹훅 URL 이 비어 있습니다 — 아래 1) 단계에서 넣으세요." ;;
esac

# ---------------------------------------------------------------------------
# 4) 최신 Claude 로그 --dry-run 점검 (실패해도 설치 자체는 계속)
# ---------------------------------------------------------------------------

say ""
if [ -d "$PROJECTS_DIR" ]; then
  if preview="$("$BIN_DIR/send-claude-log-teams.sh" --dry-run </dev/null 2>/dev/null)"; then
    header="$(printf '%s' "$preview" | "$PY" -c 'import json, sys
try:
    d = json.load(sys.stdin)
    print(d["attachments"][0]["content"]["body"][0]["text"].splitlines()[0])
except Exception:
    print("")' 2>/dev/null || true)"
    say "✓ 최신 Claude 로그로 Adaptive Card JSON 생성 확인 (전송 안 함): ${header:-[claude log] …}"
  else
    say "! 최신 Claude 로그를 읽지 못했습니다 ($PROJECTS_DIR)."
    say "  claude 를 한 번 실행한 뒤 다시 확인하세요. (설치 자체는 그대로 진행됩니다.)"
  fi
else
  say "! Claude Code 로그 폴더가 아직 없습니다: $PROJECTS_DIR"
  say "  (claude 를 한 번 실행하면 생깁니다. 설치 자체는 그대로 진행됩니다.)"
fi

# ---------------------------------------------------------------------------
# 5) 다음 단계 (웹훅 URL 저장 · Shortcuts 등록)
# ---------------------------------------------------------------------------

cat <<'EOF'

══════════════════════════════════════════════════════════════════
 다음 단계
══════════════════════════════════════════════════════════════════

1) Teams 웹훅 URL 을 클립보드에 복사한 뒤, 터미널에서 아래 한 줄 실행
   (URL 은 저장소·채팅에 남기지 말고 ~/.macble/teams.env 에만 두세요)

   (umask 077; printf 'MACBLE_TEAMS_WEBHOOK_URL=%s\n' "$(pbpaste | tr -d '\r\n')" > "$HOME/.macble/teams.env"; chmod 600 "$HOME/.macble/teams.env")

   확인 (보내지 않고 카드 JSON 만 미리보기):
   bash "$HOME/.macble/send-claude-log-teams.sh" --dry-run

   실제로 한 번 보내 보기:
   bash "$HOME/.macble/send-claude-log-teams.sh"

2) Shortcuts(단축어) 앱 → 설정(⌘,) → Advanced(고급) → 'Allow Running Scripts' 를 켠다
3) Shortcuts 앱 왼쪽 위 '+' 로 새 단축어 → 이름 'Claude 로그 팀즈로 보내기'
   → 'Run Shell Script' 추가 → 스크립트 칸에 아래 한 줄을 그대로 붙여넣기:

        /bin/bash "$HOME/.macble/send-claude-log-teams.sh"

   → ⓘ (Shortcut Details) → Add Keyboard Shortcut → 예: ⌃⌥T
     (⌃⌥E 는 Slack 로그용 단축어로 이미 쓰고 있으니 겹치지 않게)
4) 단축어 목록에 키 조합이 보이면 끝. 맥북 아무 창에서나 눌러 Teams 채널에
   [claude log] 카드가 올라오는지 확인하세요.

 자세한 설명·문제해결: https://github.com/hoonyplus/mac-android-bluetooth/blob/main/mac/README.md
══════════════════════════════════════════════════════════════════
EOF

if [ "$OPEN_SHORTCUTS" -eq 1 ] && command -v open >/dev/null 2>&1; then
  open -a Shortcuts >/dev/null 2>&1 || true
fi

exit 0
