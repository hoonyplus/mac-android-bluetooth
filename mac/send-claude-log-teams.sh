#!/bin/bash
# send-claude-log-teams.sh — Claude Code 최신 로그(마지막 어시스턴트 응답)를 Teams 웹훅으로 보낸다.
#
# macOS 단축어(Shortcuts) 의 'Run Shell Script' 에 연결하는 스크립트.
#   - ~/.claude/projects 아래에서 가장 최근에 수정된 세션 .jsonl 을 찾고 (--file 로 지정 가능)
#   - 마지막 어시스턴트 텍스트 블록을 뽑아 4,000자 안팎으로 잘라
#   - Teams 채널의 Power Automate Workflows 웹훅(또는 일반 Teams Incoming Webhook) 으로
#     Adaptive Card JSON 을 curl POST 한다.
# 터미널 창 전환 없이 뒤에서 돈다.
#
# 웹훅 URL: 환경변수 MACBLE_TEAMS_WEBHOOK_URL 또는 ~/.macble/teams.env (권한 600, 커밋 금지)
#          파일 안에 MACBLE_TEAMS_WEBHOOK_URL=https://... 한 줄.
#          URL(특히 sig= 쿼리)은 curl -K - (stdin) 로만 넘겨 ps 명령줄·로그에 남기지 않는다.
#
# 사용법: send-claude-log-teams.sh [--dry-run|--print] [--max-chars N] [--file PATH] [LOG.jsonl]
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]:-$0}")" && pwd)"
PY_HELPER="$SCRIPT_DIR/claude_logs.py"

ENV_FILE="${MACBLE_TEAMS_ENV:-$HOME/.macble/teams.env}"
STATE_DIR="${MACBLE_STATE_DIR:-$HOME/.macble}"
LOG_FILE="$STATE_DIR/send-claude-log-teams.log"
MAX_CHARS="${MACBLE_MAX_CHARS:-3800}"
PROJECTS_DIR="${MACBLE_CLAUDE_PROJECTS_DIR:-${CLAUDE_CONFIG_DIR:-$HOME/.claude}/projects}"

DRY_RUN=0
LOG_ARG=""

usage() {
  cat <<'EOF'
사용법: send-claude-log-teams.sh [옵션] [로그파일.jsonl]

Claude Code 의 가장 최근 로그에서 마지막 어시스턴트 응답을 뽑아
Teams 웹훅(Power Automate Workflows · Adaptive Card)으로 보낸다.

옵션:
  --dry-run, --print   Teams 로 보내지 않고 보낼 Adaptive Card JSON 만 stdout 으로 출력
  --file PATH          읽을 세션 로그(.jsonl) 지정 (생략 시 가장 최근 수정된 파일)
  --max-chars N        본문 최대 글자 수 (기본 3800, 전체 4000자 안팎)
  -h, --help           이 도움말

환경변수:
  MACBLE_TEAMS_WEBHOOK_URL   Teams 웹훅 URL(https://...). 없으면 ~/.macble/teams.env 에서 읽는다.
  MACBLE_TEAMS_ENV           teams.env 경로 변경 (기본 ~/.macble/teams.env)
  MACBLE_CLAUDE_PROJECTS_DIR ~/.claude/projects 대신 읽을 폴더 (테스트용)
  MACBLE_MAX_CHARS           본문 최대 글자 수 (기본 3800)
  MACBLE_STATE_DIR           로그/상태 폴더 (기본 ~/.macble)
  MACBLE_NO_NOTIFY=1         실패 시 macOS 알림 표시를 끈다
  MACBLE_TEST_CURL           curl 대신 호출할 명령 (테스트용; "$1"=Card JSON 경로, stdin=url 설정)
EOF
}

while [ $# -gt 0 ]; do
  case "$1" in
    --dry-run|--print) DRY_RUN=1 ;;
    --file)
      shift
      if [ $# -eq 0 ]; then
        echo "send-claude-log-teams: --file 뒤에 경로가 필요합니다" >&2
        exit 2
      fi
      LOG_ARG="$1"
      ;;
    --max-chars)
      shift
      if [ $# -eq 0 ]; then
        echo "send-claude-log-teams: --max-chars 뒤에 숫자가 필요합니다" >&2
        exit 2
      fi
      MAX_CHARS="$1"
      ;;
    -h|--help) usage; exit 0 ;;
    -*) echo "send-claude-log-teams: 알 수 없는 옵션: $1" >&2; usage >&2; exit 2 ;;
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
  display notification (item 1 of argv) with title "MacBLE · Claude log (Teams)"
end run
APPLESCRIPT
}

die() {
  printf 'send-claude-log-teams: %s\n' "$1" >&2
  log_line "ERROR $1"
  notify "send-claude-log-teams 실패: $1"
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
  printf 'send-claude-log-teams: python3 가 없습니다. Xcode Command Line Tools 를 설치하세요 (xcode-select --install)\n' >&2
  log_line "ERROR python3 없음"
  notify "python3 가 없습니다 (xcode-select --install)"
  exit 1
}

# ~/.macble/teams.env 에서 KEY=값 한 줄을 읽는다 (따옴표·CR 제거).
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

PYTHON_BIN="$(find_python)"

# ---------------------------------------------------------------------------
# 준비
# ---------------------------------------------------------------------------

if [ ! -f "$PY_HELPER" ]; then
  die "도우미 파일이 없습니다: $PY_HELPER"
fi

# teams.env 권한이 열려 있으면 600 으로 조인다 (웹훅 URL 파일).
if [ -f "$ENV_FILE" ]; then
  if [ -n "${MACBLE_TEST_NO_CHMOD:-}" ]; then : # 테스트용: chmod 생략
  else
    perms="$("$PYTHON_BIN" -c 'import os,sys; print("%o" % (os.stat(sys.argv[1]).st_mode & 0o777))' "$ENV_FILE" 2>/dev/null || true)"
    case "$perms" in
      ""|600|400) ;;
      *) chmod 600 "$ENV_FILE" 2>/dev/null || true ;;
    esac
  fi
fi

# ---------------------------------------------------------------------------
# 웹훅 URL 확인 (dry-run 은 URL 없이도 된다)
# ---------------------------------------------------------------------------

webhook_url=""

if [ "$DRY_RUN" -eq 0 ]; then
  webhook_url="${MACBLE_TEAMS_WEBHOOK_URL:-}"
  if [ -z "$webhook_url" ]; then
    webhook_url="$(load_env_value MACBLE_TEAMS_WEBHOOK_URL "$ENV_FILE")"
  fi
  if [ -z "$webhook_url" ]; then
    die "Teams 웹훅 URL 이 없습니다. $ENV_FILE 에 MACBLE_TEAMS_WEBHOOK_URL=https://... 를 넣고 chmod 600 하세요 (mac/README.md 참고)"
  fi
  case "$webhook_url" in
    https://?*) ;;
    *) die "Teams 웹훅 URL 은 https:// 로 시작해야 합니다 ($ENV_FILE 의 MACBLE_TEAMS_WEBHOOK_URL 확인)" ;;
  esac
  case "$webhook_url" in
    *[[:space:]]*|*\"*|*\'*|*\\*)
      die "Teams 웹훅 URL 에 공백·따옴표·역슬래시가 있습니다 ($ENV_FILE 확인)" ;;
  esac
fi

# ---------------------------------------------------------------------------
# 로그 파일 찾기 / 메시지 · Adaptive Card 만들기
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

resolve_log_path

WORK_DIR="$(mktemp -d "${TMPDIR:-/tmp}/macble-teams-log.XXXXXX")"
chmod 700 "$WORK_DIR" 2>/dev/null || true
cleanup() { rm -rf "$WORK_DIR"; }
trap cleanup EXIT

MSG_FILE="$WORK_DIR/message.txt"
CARD_FILE="$WORK_DIR/card.json"
ERR_FILE="$WORK_DIR/error.txt"
URL_FILE="$WORK_DIR/webhook.url"

if ! "$PYTHON_BIN" "$PY_HELPER" message "$LOG_PATH" "$MAX_CHARS" >"$MSG_FILE" 2>"$ERR_FILE"; then
  die "로그를 읽지 못했습니다: $(tr '\n' ' ' < "$ERR_FILE")"
fi

cat > "$WORK_DIR/build_card.py" <<'PY'
import html
import json
import sys

msg_path, card_path = sys.argv[1], sys.argv[2]
with open(msg_path, encoding="utf-8") as f:
    text = f.read().rstrip("\n")
# claude_logs.py message 는 Slack mrkdwn 용(& < >) 이스케이프를 넣는다.
# Teams Adaptive Card 의 TextBlock 은 일반 텍스트이므로 원래 문자로 되돌린다.
text = html.unescape(text)
card = {
    "type": "message",
    "attachments": [{
        "contentType": "application/vnd.microsoft.card.adaptive",
        "content": {
            "$schema": "http://adaptivecards.io/schemas/adaptive-card.json",
            "type": "AdaptiveCard",
            "version": "1.2",
            "body": [{"type": "TextBlock", "text": text, "wrap": True}],
        },
    }],
}
with open(card_path, "w", encoding="utf-8") as f:
    json.dump(card, f, ensure_ascii=False)
PY

if ! "$PYTHON_BIN" "$WORK_DIR/build_card.py" "$MSG_FILE" "$CARD_FILE" 2>"$ERR_FILE"; then
  die "Adaptive Card JSON 생성 실패: $(tr '\n' ' ' < "$ERR_FILE")"
fi

if [ "$DRY_RUN" -eq 1 ]; then
  cat "$CARD_FILE"
  printf '\n'
  exit 0
fi

# ---------------------------------------------------------------------------
# URL·오류 문구 마스킹 (웹훅 URL·호스트·sig 값이 로그에 남지 않게)
# ---------------------------------------------------------------------------

# URL 은 ps 에 보이지 않게 파일(권한 600, 작업 폴더 700)에 두고 python 이 읽는다.
printf '%s' "$webhook_url" > "$URL_FILE"
chmod 600 "$URL_FILE" 2>/dev/null || true

# stdin 의 글에서 웹훅 URL·호스트·쿼리 값(sig 등)을 마스킹해 stdout 으로 낸다.
# (heredoc 을 쓰면 stdin 을 python 코드로 빼앗기므로 스크립트는 파일로 둔다.)
cat > "$WORK_DIR/redact.py" <<'PY'
import sys
import urllib.parse

try:
    with open(sys.argv[1], encoding="utf-8") as f:
        url = f.read().strip()
except OSError:
    url = ""
text = sys.stdin.read()
if url:
    text = text.replace(url, "<webhook-url>")
    try:
        u = urllib.parse.urlsplit(url)
        if u.netloc:
            text = text.replace(u.netloc, "<webhook-host>")
        if u.hostname and u.hostname != u.netloc:
            text = text.replace(u.hostname, "<webhook-host>")
        for _k, v in urllib.parse.parse_qsl(u.query, keep_blank_values=True):
            if len(v) >= 4:
                text = text.replace(v, "***")
    except ValueError:
        pass
sys.stdout.write(text)
PY

redact_text() {
  "$PYTHON_BIN" "$WORK_DIR/redact.py" "$URL_FILE"
}

# ---------------------------------------------------------------------------
# Teams 웹훅으로 전송 (URL 은 curl -K - 로 stdin 으로만 넘긴다)
# ---------------------------------------------------------------------------

rc=0
if [ -n "${MACBLE_TEST_CURL:-}" ]; then
  response="$(printf 'url = "%s"\n' "$webhook_url" | "$MACBLE_TEST_CURL" "$CARD_FILE" 2>"$ERR_FILE")" || rc=$?
else
  response="$(printf 'url = "%s"\n' "$webhook_url" | \
    curl -sS --max-time 25 -X POST -K - \
      -H 'Content-Type: application/json; charset=utf-8' \
      --data-binary @"$CARD_FILE" \
      -w '\n%{http_code}' 2>"$ERR_FILE")" || rc=$?
fi

if [ "$rc" -ne 0 ]; then
  err_text="$(tr '\n' ' ' < "$ERR_FILE")"
  die "Teams 요청 실패 (curl exit $rc): $(printf '%s' "$err_text" | redact_text)"
fi

http_code="$(printf '%s' "$response" | tail -n 1 | tr -d '[:space:]')"
resp_body="$(printf '%s' "$response" | sed '$d')"

case "$http_code" in
  2[0-9][0-9]) ;;
  *)
    snippet="$(printf '%s' "$resp_body" | tr '\n' ' ' | cut -c 1-200)"
    snippet="$(printf '%s' "$snippet" | redact_text)"
    die "Teams 전송 실패 http=$http_code $snippet"
    ;;
esac

log_line "OK http=$http_code file=$LOG_PATH"
printf 'OK http=%s\n' "$http_code"
exit 0
