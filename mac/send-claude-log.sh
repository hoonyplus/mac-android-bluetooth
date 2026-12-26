#!/bin/bash
# send-claude-log.sh — Claude Code 최신 로그(마지막 어시스턴트 응답)를 Slack 로 보낸다.
#
# macOS 단축어(Shortcuts) 쪽 단축키 Ctrl+Option+E 에 연결하는 스크립트.
#   - ~/.claude/projects 아래에서 가장 최근에 수정된 세션 .jsonl 을 찾고
#     (인자로 파일을 지정할 수 있음)
#   - 마지막 어시스턴트 텍스트 블록을 뽑아 4,000자 안팎으로 잘라
#   - Slack chat.postMessage (channel C0CVBMWSUKV = #claude-remote) 로 curl POST.
# 터미널 창 전환 없이 뒤에서 돈다.
#
# 토큰: 환경변수 MACBLE_SLACK_TOKEN 또는 ~/.macble/slack.env (권한 600, 커밋 금지)
#       파일 안에 MACBLE_SLACK_TOKEN=xoxb-... 한 줄.
#
# 사용법: send-claude-log.sh [--dry-run] [--max-chars N] [--file PATH] [LOG.jsonl]
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]:-$0}")" && pwd)"
PY_HELPER="$SCRIPT_DIR/claude_logs.py"

ENV_FILE="${MACBLE_SLACK_ENV:-$HOME/.macble/slack.env}"
DEFAULT_CHANNEL="C0CVBMWSUKV"
STATE_DIR="${MACBLE_STATE_DIR:-$HOME/.macble}"
LOG_FILE="$STATE_DIR/send-claude-log.log"
MAX_CHARS="${MACBLE_MAX_CHARS:-3800}"
PROJECTS_DIR="${MACBLE_CLAUDE_PROJECTS_DIR:-${CLAUDE_CONFIG_DIR:-$HOME/.claude}/projects}"

DRY_RUN=0
LOG_ARG=""

usage() {
  cat <<'EOF'
사용법: send-claude-log.sh [옵션] [로그파일.jsonl]

Claude Code 의 가장 최근 로그에서 마지막 어시스턴트 응답을 뽑아
Slack #claude-remote (C0CVBMWSUKV) 로 보낸다.

옵션:
  --dry-run, --print   Slack 으로 보내지 않고 완성된 메시지 텍스트만 stdout 으로 출력
  --file PATH          읽을 세션 로그(.jsonl) 지정 (생략 시 가장 최근 수정된 파일)
  --max-chars N        본문 최대 글자 수 (기본 3800, 전체 4000자 안팎)
  -h, --help           이 도움말

환경변수:
  MACBLE_SLACK_TOKEN            Slack 봇 토큰(xoxb-...). 없으면 ~/.macble/slack.env 에서 읽는다.
  MACBLE_SLACK_CHANNEL          채널 ID (기본 C0CVBMWSUKV = #claude-remote)
  MACBLE_SLACK_ENV              slack.env 경로 변경 (기본 ~/.macble/slack.env)
  MACBLE_CLAUDE_PROJECTS_DIR    ~/.claude/projects 대신 읽을 폴더 (테스트용)
  MACBLE_MAX_CHARS              본문 최대 글자 수 (기본 3800)
  MACBLE_STATE_DIR              로그/상태 폴더 (기본 ~/.macble)
  MACBLE_NO_NOTIFY=1            실패 시 macOS 알림 표시를 끈다
  MACBLE_TEST_CURL              curl 대신 호출할 명령 (테스트용)
EOF
}

while [ $# -gt 0 ]; do
  case "$1" in
    --dry-run|--print) DRY_RUN=1 ;;
    --file)
      shift
      if [ $# -eq 0 ]; then
        echo "send-claude-log: --file 뒤에 경로가 필요합니다" >&2
        exit 2
      fi
      LOG_ARG="$1"
      ;;
    --max-chars)
      shift
      if [ $# -eq 0 ]; then
        echo "send-claude-log: --max-chars 뒤에 숫자가 필요합니다" >&2
        exit 2
      fi
      MAX_CHARS="$1"
      ;;
    -h|--help) usage; exit 0 ;;
    -*) echo "send-claude-log: 알 수 없는 옵션: $1" >&2; usage >&2; exit 2 ;;
    *) LOG_ARG="$1" ;;
  esac
  shift
done

# ---------------------------------------------------------------------------
# 상태 로그 / 알림 / 오류
# ---------------------------------------------------------------------------

log_line() {
  mkdir -p "$STATE_DIR" 2>/dev/null || true
  printf '%s %s\n' "$(date '+%Y-%m-%d %H:%M:%S')" "$1" >> "$LOG_FILE" 2>/dev/null || true
  # 로그가 너무 길어지지 않게 마지막 200줄만 남긴다.
  if [ -f "$LOG_FILE" ]; then
    tail -n 200 "$LOG_FILE" > "$LOG_FILE.tmp.$$" 2>/dev/null && mv "$LOG_FILE.tmp.$$" "$LOG_FILE" 2>/dev/null || rm -f "$LOG_FILE.tmp.$$" 2>/dev/null || true
  fi
}

notify() {
  # Shortcuts 에서는 stderr 가 안 보이므로 macOS 알림으로도 알린다.
  if [ -n "${MACBLE_NO_NOTIFY:-}" ]; then return 0; fi
  if ! command -v osascript >/dev/null 2>&1; then return 0; fi
  osascript - "$1" >/dev/null 2>&1 <<'APPLESCRIPT' || true
on run argv
  display notification (item 1 of argv) with title "MacBLE · Claude log"
end run
APPLESCRIPT
}

die() {
  printf 'send-claude-log: %s\n' "$1" >&2
  log_line "ERROR $1"
  notify "send-claude-log 실패: $1"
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
  printf 'send-claude-log: python3 가 없습니다. Xcode Command Line Tools 를 설치하세요 (xcode-select --install)\n' >&2
  log_line "ERROR python3 없음"
  notify "python3 가 없습니다 (xcode-select --install)"
  exit 1
}

# ~/.macble/slack.env 에서 KEY=값 한 줄을 읽는다 (따옴표·CR 제거).
load_env_value() {
  local key="$1" file="$2" line val
  [ -f "$file" ] || return 0
  line="$(grep -E "^[[:space:]]*${key}[[:space:]]*=" "$file" 2>/dev/null | tail -n 1 || true)"
  [ -n "$line" ] || return 0
  val="${line#*=}"
  val="$(printf '%s' "$val" | tr -d '\r' | sed -e 's/^[[:space:]]*//' -e 's/[[:space:]]*$//')"
  case "$val" in
    \"*\") val="${val#\"}"; val="${val%\"}" ;;
    \'*\') val="${val#\'}"; val="${val%\'}" ;;
  esac
  printf '%s' "$val"
}

# ---------------------------------------------------------------------------
# 로그 파일 찾기 / 메시지 만들기
# ---------------------------------------------------------------------------

LOG_PATH=""

resolve_log_path() {
  if [ -n "$LOG_ARG" ]; then
    if [ ! -f "$LOG_ARG" ]; then
      die "로그 파일이 없습니다: $LOG_ARG"
    fi
    LOG_PATH="$LOG_ARG"
    return 0
  fi
  if [ ! -d "$PROJECTS_DIR" ]; then
    die "Claude Code 로그 폴더가 없습니다: $PROJECTS_DIR (claude 를 한 번 이상 실행했는지 확인하세요)"
  fi
  local found
  if ! found="$("$PYTHON_BIN" "$PY_HELPER" latest "$PROJECTS_DIR" 2>&1)"; then
    die "최신 Claude 로그를 찾지 못했습니다: $found"
  fi
  if [ -z "$found" ] || [ ! -f "$found" ]; then
    die "최신 Claude 로그를 찾지 못했습니다: $PROJECTS_DIR"
  fi
  LOG_PATH="$found"
}

PYTHON_BIN="$(find_python)"

# ---------------------------------------------------------------------------
# 준비
# ---------------------------------------------------------------------------

if [ ! -f "$PY_HELPER" ]; then
  die "도우미 파일이 없습니다: $PY_HELPER"
fi

# slack.env 권한이 열려 있으면 600 으로 조인다 (토큰 파일).
if [ -f "$ENV_FILE" ]; then
  if [ -n "${MACBLE_TEST_NO_CHMOD:-}" ]; then :
  else
    perms="$("$PYTHON_BIN" -c 'import os,sys; print("%o" % (os.stat(sys.argv[1]).st_mode & 0o777))' "$ENV_FILE" 2>/dev/null || true)"
    case "$perms" in
      ""|600|400) ;;
      *) chmod 600 "$ENV_FILE" 2>/dev/null || true ;;
    esac
  fi
fi

# ---------------------------------------------------------------------------
# 토큰 확인 (dry-run 은 토큰 없이도 된다)
# ---------------------------------------------------------------------------

token=""
channel=""

if [ "$DRY_RUN" -eq 0 ]; then
  token="${MACBLE_SLACK_TOKEN:-}"
  if [ -z "$token" ]; then
    token="$(load_env_value MACBLE_SLACK_TOKEN "$ENV_FILE")"
  fi
  if [ -z "$token" ]; then
    die "Slack 토큰이 없습니다. $ENV_FILE 에 MACBLE_SLACK_TOKEN=xoxb-... 를 넣고 chmod 600 하세요 (mac/README.md 참고)"
  fi
  if ! printf '%s' "$token" | grep -Eq '^xox[bpa]-[A-Za-z0-9-]+$'; then
    die "Slack 토큰 형식이 아닙니다 ($ENV_FILE 의 MACBLE_SLACK_TOKEN 은 xoxb-... 봇 토큰이어야 합니다)"
  fi
  channel="${MACBLE_SLACK_CHANNEL:-}"
  if [ -z "$channel" ]; then
    channel="$(load_env_value MACBLE_SLACK_CHANNEL "$ENV_FILE")"
  fi
  if [ -z "$channel" ]; then
    channel="$DEFAULT_CHANNEL"
  fi
fi

# ---------------------------------------------------------------------------
# 메시지 작성
# ---------------------------------------------------------------------------

resolve_log_path

WORK_DIR="$(mktemp -d "${TMPDIR:-/tmp}/macble-claude-log.XXXXXX")"
chmod 700 "$WORK_DIR" 2>/dev/null || true
cleanup() { rm -rf "$WORK_DIR"; }
trap cleanup EXIT

MSG_FILE="$WORK_DIR/message.txt"
ERR_FILE="$WORK_DIR/error.txt"

if ! "$PYTHON_BIN" "$PY_HELPER" message "$LOG_PATH" "$MAX_CHARS" >"$MSG_FILE" 2>"$ERR_FILE"; then
  die "로그를 읽지 못했습니다: $(tr '\n' ' ' < "$ERR_FILE")"
fi

if [ "$DRY_RUN" -eq 1 ]; then
  cat "$MSG_FILE"
  exit 0
fi

# ---------------------------------------------------------------------------
# Slack chat.postMessage 로 전송
# ---------------------------------------------------------------------------

if [ -n "${MACBLE_TEST_CURL:-}" ]; then
  if ! response="$("$MACBLE_TEST_CURL" "$MSG_FILE" 2>"$ERR_FILE")"; then
    die "Slack 요청(테스트 curl) 실패: $(tr '\n' ' ' < "$ERR_FILE")"
  fi
else
  # 토큰은 curl -K - (stdin) 로 넘겨 ps 명령줄에 보이지 않게 한다.
  if ! response="$(printf 'header = "Authorization: Bearer %s"\n' "$token" | \
      curl -sS --max-time 25 -X POST 'https://slack.com/api/chat.postMessage' \
        -K - \
        -H 'Content-Type: application/x-www-form-urlencoded; charset=utf-8' \
        --data-urlencode "channel=$channel" \
        --data-urlencode "text@$MSG_FILE" \
        --data-urlencode 'unfurl_links=false' \
        --data-urlencode 'unfurl_media=false' \
        --data-urlencode 'mrkdwn=true' 2>"$ERR_FILE")"; then
    die "Slack 요청(curl) 실패: $(tr '\n' ' ' < "$ERR_FILE")"
  fi
fi

check="$(printf '%s' "$response" | "$PYTHON_BIN" -c 'import json, sys
raw = sys.stdin.read()
try:
    d = json.loads(raw)
except Exception:
    print("응답이 JSON 이 아닙니다: " + raw[:200].replace("\n", " "))
    sys.exit(2)
if d.get("ok") is True:
    print("ts=" + str(d.get("ts", "")) + " channel=" + str(d.get("channel", "")))
    sys.exit(0)
print("Slack 오류: " + str(d.get("error", "unknown")))
sys.exit(1)')" || die "Slack 전송 실패 — $check"

log_line "OK channel=$channel file=$LOG_PATH $check"
printf 'OK %s\n' "$check"
exit 0
