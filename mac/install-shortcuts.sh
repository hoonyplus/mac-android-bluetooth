#!/bin/bash
# install-shortcuts.sh — MacBLE 클로드 단축키 2개 설치 도우미 (macOS)
#
# 하는 일
#   1) 필수 도구 확인 (python3, curl)
#   2) 스크립트에 실행 권한 부여
#   3) ~/.macble 폴더(700) + ~/.macble/slack.env 템플릿(600) 준비
#   4) 최신 Claude 로그 미리보기 (전송 안 함)
#   5) Shortcuts 앱에 넣을 "Run Shell Script" 한 줄과 GUI 등록 순서를 실제 경로로 출력
#   6) Shortcuts 앱 열기 (--no-open 이면 안 연다)
#
# macOS 의 단축어(Shortcuts) 앱에는 .shortcut 파일을 명령줄로 '만들어' 넣는 기능이 없다
# (`shortcuts` CLI 는 list / run / view / sign 만 제공). 공유용 .shortcut 파일은 Apple 서명이
# 필요해 저장소에 미리 만들어 둘 수도 없으므로, 이 스크립트는 GUI 등록 절차를 안내한다.
#
# --skhd 옵션: brew 의 skhd 로 같은 단축키를 쓰는 대안 설정을 ~/.config/skhd/skhdrc 에 넣는다.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]:-$0}")" && pwd)"
ENV_FILE="${MACBLE_SLACK_ENV:-$HOME/.macble/slack.env}"
PROJECTS_DIR="${MACBLE_CLAUDE_PROJECTS_DIR:-${CLAUDE_CONFIG_DIR:-$HOME/.claude}/projects}"
OPEN_SHORTCUTS=1
SKHD=0

usage() {
  cat <<'EOF'
사용법: install-shortcuts.sh [--no-open] [--skhd]

  --no-open   Shortcuts 앱을 자동으로 열지 않는다
  --skhd      대안: brew skhd 설정(~/.config/skhd/skhdrc)에 단축키 두 개를 추가한다
  -h, --help  이 도움말
EOF
}

while [ $# -gt 0 ]; do
  case "$1" in
    --no-open) OPEN_SHORTCUTS=0 ;;
    --skhd) SKHD=1 ;;
    -h|--help) usage; exit 0 ;;
    *) echo "install-shortcuts: 알 수 없는 옵션: $1" >&2; usage >&2; exit 2 ;;
  esac
  shift
done

say() { printf '%s\n' "$*"; }

if [ "$(uname -s)" != "Darwin" ] && [ -z "${MACBLE_ALLOW_NON_MAC:-}" ]; then
  cat >&2 <<'EOF'
이 스크립트는 macOS 전용입니다 (Shortcuts 앱·osascript 사용).
맥북에서 실행하세요:  bash mac/install-shortcuts.sh
EOF
  exit 1
fi

# ---------------------------------------------------------------------------
# 1) 필수 도구
# ---------------------------------------------------------------------------

if ! command -v python3 >/dev/null 2>&1 && [ ! -x /usr/bin/python3 ]; then
  echo "python3 가 없습니다. 'xcode-select --install' 로 Command Line Tools 를 설치하세요." >&2
  exit 1
fi
if ! command -v curl >/dev/null 2>&1; then
  echo "curl 이 없습니다 (보통 macOS 에 기본 포함)." >&2
  exit 1
fi

chmod +x "$SCRIPT_DIR/send-claude-log.sh" "$SCRIPT_DIR/continue-claude.sh" "$SCRIPT_DIR/install-shortcuts.sh" 2>/dev/null || true

# ---------------------------------------------------------------------------
# 2) ~/.macble + slack.env 템플릿 (600)
# ---------------------------------------------------------------------------

umask 077
mkdir -p "$HOME/.macble"
chmod 700 "$HOME/.macble" 2>/dev/null || true
mkdir -p "$(dirname "$ENV_FILE")"
chmod 700 "$(dirname "$ENV_FILE")" 2>/dev/null || true

if [ -f "$ENV_FILE" ]; then
  chmod 600 "$ENV_FILE" 2>/dev/null || true
  say "✓ $ENV_FILE 있음 (권한 600 확인)"
else
  cat > "$ENV_FILE" <<'EOF'
# MacBLE 클로드 로그 → 슬랙 단축키 설정 (절대 깃허브·채팅에 올리지 마세요)
# Slack 봇(claude-bt) 의 Bot User OAuth Token (xoxb-...) 로 바꿔 넣으세요.
# App-Level Token(xapp-...) 은 S7 MacBLE 앱의 Socket Mode 용이라 여기엔 필요 없습니다.
MACBLE_SLACK_TOKEN=xoxb-여기에_봇토큰
# 아래는 기본값이라 비워 둬도 됩니다.
# MACBLE_SLACK_CHANNEL=C0CVBMWSUKV
EOF
  chmod 600 "$ENV_FILE"
  say "✓ $ENV_FILE 템플릿 생성 (권한 600)"
  say "  → 이 파일을 열어 MACBLE_SLACK_TOKEN=xoxb-... 를 실제 봇 토큰으로 바꾸세요."
fi

TOKEN_VALUE="$(sed -n 's/^[[:space:]]*MACBLE_SLACK_TOKEN[[:space:]]*=[[:space:]]*//p' "$ENV_FILE" 2>/dev/null | tail -n 1 | tr -d '\r' || true)"
case "$TOKEN_VALUE" in
  xoxb-[A-Za-z0-9-]*)
    case "$TOKEN_VALUE" in
      *여기*|*봇토큰*) say "! 아직 토큰이 템플릿 그대로입니다 — $ENV_FILE 의 MACBLE_SLACK_TOKEN 을 실제 xoxb- 토큰으로 바꾸세요." ;;
      *) say "✓ 토큰 모양 확인됨 (xoxb-…, 내용은 표시하지 않음)" ;;
    esac
    ;;
  *)
    say "! 아직 토큰이 비어 있거나 템플릿 그대로입니다 — $ENV_FILE 의 MACBLE_SLACK_TOKEN 을 실제 xoxb- 토큰으로 바꾸세요."
    ;;
esac

# ---------------------------------------------------------------------------
# 3) 최신 Claude 로그 미리보기 (보내지 않음)
# ---------------------------------------------------------------------------

if [ -d "$PROJECTS_DIR" ]; then
  if preview="$("$SCRIPT_DIR/send-claude-log.sh" --dry-run 2>/dev/null)"; then
    say ""
    say "✓ 최신 Claude 로그 미리보기 (Slack 으로 보내지 않음):"
    printf '%s\n' "$preview" | head -n 4 | sed 's/^/    /'
    say "    …"
  else
    say "! 최신 Claude 로그를 찾지 못했습니다 ($PROJECTS_DIR). claude 를 한 번 실행한 뒤 다시 확인하세요."
  fi
else
  say "! Claude Code 로그 폴더가 아직 없습니다: $PROJECTS_DIR"
  say "  (claude 를 한 번 실행하면 생깁니다. 설치 자체는 그대로 진행해도 됩니다.)"
fi

# ---------------------------------------------------------------------------
# 4) Shortcuts 앱 GUI 등록 안내
# ---------------------------------------------------------------------------

quote_sh() {
  printf "'%s'" "$(printf '%s' "$1" | sed "s/'/'\\\\''/g")"
}

CMD_LOG="/bin/bash $(quote_sh "$SCRIPT_DIR/send-claude-log.sh")"
CMD_CONT="/bin/bash $(quote_sh "$SCRIPT_DIR/continue-claude.sh")"

say ""
say "══════════════════════════════════════════════════════════════════"
say " Shortcuts 앱에 단축어 2개 등록 (GUI, 5분)"
say "══════════════════════════════════════════════════════════════════"
say ""
say "0) 먼저: Shortcuts 앱 → 메뉴 막대 Shortcuts → Settings…(⌘,) → Advanced"
say "   → 'Allow Running Scripts' 를 켠다. (꺼져 있으면 Run Shell Script 를 추가·실행할 수 없음)"
say ""
say "1) Shortcuts 앱 왼쪽 위 '+' 로 새 단축어 → 이름을 'Claude 로그 보내기' 로 변경"
say "   → 오른쪽 검색창에서 'Run Shell Script' 를 찾아 더블클릭(또는 드래그)"
say "   → 스크립트 칸에 아래 한 줄을 그대로 붙여넣기:"
say ""
say "        $CMD_LOG"
say ""
say "   → 'Input From' 등은 그대로 둔다 (입력 없음)."
say "   → 오른쪽 위 ⓘ (Shortcut Details) → Add Keyboard Shortcut → ⌃⇧E (Ctrl+Shift+E) 누르기"
say ""
say "2) '+' 로 새 단축어 → 이름을 'Claude 재개' 로 변경 → 'Run Shell Script' 추가"
say "   → 스크립트 칸에 아래 한 줄을 그대로 붙여넣기:"
say ""
say "        $CMD_CONT"
say ""
say "   → ⓘ → Add Keyboard Shortcut → ⌃⌥Z (Ctrl+Option+Z) 누르기"
say ""
say "3) 확인"
say "   • Shortcuts 목록에서 두 단축어 옆에 키 조합이 보이면 끝."
say "   • 맥북 아무 창에서나 ⌃⇧E 를 누르면 슬랙 #claude-remote 로 로그가 올라온다."
say "   • ⌃⌥Z 를 누르면 Terminal 새 창에서 claude --continue 가 실행된다."
say "     (처음엔 macOS 가 'Shortcuts 이 Terminal 을 제어하려고 합니다' 를 물으면 허용)"
say ""
say "  자세한 설명·문제해결·보안 주의: $SCRIPT_DIR/README.md"
say "══════════════════════════════════════════════════════════════════"

# ---------------------------------------------------------------------------
# 5) 대안: skhd
# ---------------------------------------------------------------------------

if [ "$SKHD" -eq 1 ]; then
  say ""
  say "── 대안: skhd (brew) ──"
  if ! command -v brew >/dev/null 2>&1; then
    say "Homebrew 가 없습니다. https://brew.sh 를 먼저 설치한 뒤 다시 실행하세요."
  else
    brew install skhd || say "! brew install skhd 실패 — 계속 진행"
  fi
  SKHDRC="$HOME/.config/skhd/skhdrc"
  mkdir -p "$HOME/.config/skhd"
  BLOCK="# >>> macble claude shortcuts >>>
ctrl + shift - e : $(quote_sh "$SCRIPT_DIR/send-claude-log.sh")
ctrl + alt - z : $(quote_sh "$SCRIPT_DIR/continue-claude.sh")
# <<< macble claude shortcuts <<<"
  if command -v python3 >/dev/null 2>&1 || [ -x /usr/bin/python3 ]; then
    PY_FOR_SKHD="$(command -v python3 2>/dev/null || true)"
    [ -n "$PY_FOR_SKHD" ] || PY_FOR_SKHD=/usr/bin/python3
    "$PY_FOR_SKHD" - "$SKHDRC" "$BLOCK" <<'PY'
import sys
path, block = sys.argv[1], sys.argv[2]
begin = "# >>> macble claude shortcuts >>>"
end = "# <<< macble claude shortcuts <<<"
try:
    old = open(path, encoding="utf-8").read()
except FileNotFoundError:
    old = ""
if begin in old and end in old:
    pre = old.split(begin, 1)[0]
    post = old.split(end, 1)[1].lstrip("\n")
    new = pre + block + ("\n" + post if post else "\n")
else:
    if old and not old.endswith("\n"):
        old += "\n"
    new = old + ("\n" if old else "") + block + "\n"
open(path, "w", encoding="utf-8").write(new)
PY
    say "✓ $SKHDRC 에 단축키 두 줄을 넣었습니다 (기존 설정 유지)."
  fi
  say "  실행: brew services start skhd"
  say "  첫 실행 시 시스템 설정 → 개인정보 보호 및 보안 → 입력 모니터링(손쉬운 사용)에서 skhd 를 허용하세요."
fi

if [ "$OPEN_SHORTCUTS" -eq 1 ] && command -v open >/dev/null 2>&1; then
  open -a Shortcuts >/dev/null 2>&1 || true
fi

exit 0
