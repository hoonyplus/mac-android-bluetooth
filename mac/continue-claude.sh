#!/bin/bash
# continue-claude.sh — Terminal 창을 열어 직전 Claude Code 세션을 `claude --continue` 로 이어서 띄운다.
#
# macOS 단축어(Shortcuts) 쪽 단축키 Ctrl+Option+Z 에 연결하는 스크립트.
#   - 가장 최근 Claude 세션 로그(~/.claude/projects/**/*.jsonl)의 cwd 를 찾아
#     그 폴더에서 `claude --continue` 를 실행하도록 Terminal 에 명령을 보낸다
#     (AppleScript `do script`). cwd 를 못 찾으면 홈 폴더에서 실행.
#   - 첫 실행 때 macOS 가 "Shortcuts 이 Terminal 을 제어하려고 합니다" 를 물으면 허용.
#
# 사용법: continue-claude.sh [--print] [--dir PATH]
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]:-$0}")" && pwd)"
PY_HELPER="$SCRIPT_DIR/claude_logs.py"

STATE_DIR="${MACBLE_STATE_DIR:-$HOME/.macble}"
LOG_FILE="$STATE_DIR/continue-claude.log"
PROJECTS_DIR="${MACBLE_CLAUDE_PROJECTS_DIR:-${CLAUDE_CONFIG_DIR:-$HOME/.claude}/projects}"
CLAUDE_CMD="${MACBLE_CLAUDE_CMD:-claude --continue}"
OSASCRIPT_BIN="${MACBLE_OSASCRIPT:-osascript}"

TARGET_DIR=""
PRINT_ONLY=0

usage() {
  cat <<'EOF'
사용법: continue-claude.sh [옵션]

Terminal 새 창을 열어 직전 Claude Code 세션을 `claude --continue` 로 이어서 띄운다.

옵션:
  --print           Terminal 을 열지 않고, 실행할 명령만 출력 (테스트용)
  --dir PATH        이 폴더에서 실행 (생략 시 최신 Claude 세션 로그의 cwd, 그다음 $HOME)
  -h, --help        이 도움말

환경변수:
  MACBLE_CLAUDE_CMD            실행할 명령 (기본 "claude --continue")
  MACBLE_CONTINUE_DIR          기본 작업 폴더 지정 (--dir 보다 우선순위 낮음)
  MACBLE_CLAUDE_PROJECTS_DIR   ~/.claude/projects 대신 찾을 폴더 (테스트용)
  MACBLE_STATE_DIR             로그 폴더 (기본 ~/.macble)
  MACBLE_NO_NOTIFY=1           실패 시 macOS 알림 표시를 끈다
  MACBLE_OSASCRIPT             osascript 대신 호출할 명령 (테스트용)
EOF
}

while [ $# -gt 0 ]; do
  case "$1" in
    --print|--dry-run) PRINT_ONLY=1 ;;
    --dir)
      shift
      if [ $# -eq 0 ]; then
        echo "continue-claude: --dir 뒤에 경로가 필요합니다" >&2
        exit 2
      fi
      TARGET_DIR="$1"
      ;;
    -h|--help) usage; exit 0 ;;
    -*) echo "continue-claude: 알 수 없는 옵션: $1" >&2; usage >&2; exit 2 ;;
    *) TARGET_DIR="$1" ;;
  esac
  shift
done

log_line() {
  mkdir -p "$STATE_DIR" 2>/dev/null || true
  printf '%s %s\n' "$(date '+%Y-%m-%d %H:%M:%S')" "$1" >> "$LOG_FILE" 2>/dev/null || true
  if [ -f "$LOG_FILE" ]; then
    tail -n 200 "$LOG_FILE" > "$LOG_FILE.tmp.$$" 2>/dev/null && mv "$LOG_FILE.tmp.$$" "$LOG_FILE" 2>/dev/null || rm -f "$LOG_FILE.tmp.$$" 2>/dev/null || true
  fi
}

notify() {
  if [ -n "${MACBLE_NO_NOTIFY:-}" ]; then return 0; fi
  if [ "$OSASCRIPT_BIN" = "osascript" ] && ! command -v osascript >/dev/null 2>&1; then return 0; fi
  "$OSASCRIPT_BIN" - "$1" >/dev/null 2>&1 <<'APPLESCRIPT' || true
on run argv
  display notification (item 1 of argv) with title "MacBLE · Claude continue"
end run
APPLESCRIPT
}

die() {
  printf 'continue-claude: %s\n' "$1" >&2
  log_line "ERROR $1"
  notify "continue-claude 실패: $1"
  exit 1
}

find_python() {
  if [ -n "${MACBLE_PYTHON:-}" ] && [ -x "${MACBLE_PYTHON}" ]; then
    printf '%s' "$MACBLE_PYTHON"
    return 0
  fi
  if command -v python3 >/dev/null 2>&1; then
    command -v python3
    return 0
  fi
  if [ -x /usr/bin/python3 ]; then
    printf '%s' /usr/bin/python3
    return 0
  fi
  die "python3 가 없습니다. Xcode Command Line Tools 를 설치하세요 (xcode-select --install)"
}

PYTHON_BIN="$(find_python)"

# ---------------------------------------------------------------------------
# 작업 폴더 결정: --dir > MACBLE_CONTINUE_DIR > 최신 세션 로그의 cwd > $HOME
# ---------------------------------------------------------------------------

if [ -z "$TARGET_DIR" ] && [ -n "${MACBLE_CONTINUE_DIR:-}" ]; then
  TARGET_DIR="$MACBLE_CONTINUE_DIR"
fi

if [ -z "$TARGET_DIR" ] && [ -f "$PY_HELPER" ] && [ -d "$PROJECTS_DIR" ]; then
  latest="$("$PYTHON_BIN" "$PY_HELPER" latest "$PROJECTS_DIR" 2>/dev/null || true)"
  if [ -n "$latest" ]; then
    TARGET_DIR="$("$PYTHON_BIN" "$PY_HELPER" cwd "$latest" 2>/dev/null || true)"
  fi
fi

if [ -z "$TARGET_DIR" ] || [ ! -d "$TARGET_DIR" ]; then
  TARGET_DIR="$HOME"
fi

# POSIX 셸용 작은따옴표 인용
quote_sh() {
  printf "'%s'" "$(printf '%s' "$1" | sed "s/'/'\\\\''/g")"
}

DIR_Q="$(quote_sh "$TARGET_DIR")"
# Shortcuts 의 Run Shell Script 는 PATH 가 짧을 수 있어 claude 가 흔히 있는 경로를 앞에 붙인다.
COMMAND="cd $DIR_Q && export PATH=\"\$HOME/.local/bin:\$HOME/.npm-global/bin:/opt/homebrew/bin:/usr/local/bin:\$PATH\"; $CLAUDE_CMD"

if [ "$PRINT_ONLY" -eq 1 ]; then
  printf '%s\n' "$COMMAND"
  exit 0
fi

if [ "$OSASCRIPT_BIN" = "osascript" ] && ! command -v osascript >/dev/null 2>&1; then
  die "osascript 가 없습니다 (이 스크립트는 macOS Terminal 전용입니다). 명령 미리보기는 --print"
fi

ERR_FILE="$(mktemp "${TMPDIR:-/tmp}/macble-continue.XXXXXX")"
cleanup() { rm -f "$ERR_FILE"; }
trap cleanup EXIT

if ! "$OSASCRIPT_BIN" - "$COMMAND" >/dev/null 2>"$ERR_FILE" <<'APPLESCRIPT'
on run argv
  set cmd to item 1 of argv
  tell application "Terminal"
    activate
    do script cmd
  end tell
end run
APPLESCRIPT
then
  err="$(tr '\n' ' ' < "$ERR_FILE")"
  case "$err" in
    *-1743*|*"Not authorized"*|*"not authorized"*|*"허용"*)
      die "Terminal 제어 권한이 없습니다. 시스템 설정 → 개인정보 보호 및 보안 → 자동화 에서 Shortcuts(또는 실행 주체)의 Terminal 제어를 켜세요 [$err]"
      ;;
    *)
      die "Terminal 실행 실패: $err"
      ;;
  esac
fi

log_line "OK dir=$TARGET_DIR cmd=$CLAUDE_CMD"
printf 'OK Terminal 에서 실행: %s\n' "$CLAUDE_CMD"
exit 0
