#!/bin/bash
# run-tests.sh — mac/ 스크립트 로컬 테스트 (Linux/macOS 공통, macOS 전용 명령은 가짜로 대체)
#
#   bash mac/tests/run-tests.sh
#
# 검증 범위: claude_logs.py 파싱·잘라내기·이스케이프, send-claude-log.sh(--dry-run·토큰 없음·가짜 curl),
#            continue-claude.sh(--print·가짜 osascript), install-shortcuts.sh 출력, bash -n.
# macOS 실기기(Shortcuts 앱·AppleScript·Terminal)는 여기서 실행하지 않는다.
set -u

SCRIPT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
PY="$SCRIPT_DIR/claude_logs.py"
SEND="$SCRIPT_DIR/send-claude-log.sh"
CONT="$SCRIPT_DIR/continue-claude.sh"
INSTALL="$SCRIPT_DIR/install-shortcuts.sh"
SEND_TEAMS="$SCRIPT_DIR/send-claude-log-teams.sh"
INSTALL_TEAMS="$SCRIPT_DIR/install-teams-log.sh"

TMP="$(mktemp -d "${TMPDIR:-/tmp}/macble-mac-tests.XXXXXX")"
cleanup() { rm -rf "$TMP"; }
trap cleanup EXIT

PASS=0
FAIL=0

ok() { PASS=$((PASS + 1)); printf '  ok   %s\n' "$1"; }
ng() { FAIL=$((FAIL + 1)); printf '  FAIL %s\n' "$1"; [ -n "${2:-}" ] && printf '       %s\n' "$2"; }

assert_contains() { # name haystack needle
  case "$2" in
    *"$3"*) ok "$1" ;;
    *) ng "$1" "expected to contain: $3" ;;
  esac
}

assert_not_contains() { # name haystack needle
  case "$2" in
    *"$3"*) ng "$1" "should NOT contain: $3" ;;
    *) ok "$1" ;;
  esac
}

assert_eq() { # name actual expected
  if [ "$2" = "$3" ]; then ok "$1"; else ng "$1" "expected [$3] got [$2]"; fi
}

PROJECTS="$TMP/projects"
WORK="$TMP/work"
mkdir -p "$WORK"

# ---------------------------------------------------------------------------
# fixtures
# ---------------------------------------------------------------------------
python3 - "$TMP" <<'PY'
import json, os, sys

tmp = sys.argv[1]
projects = os.path.join(tmp, "projects")
work = os.path.join(tmp, "work")
cwd = os.path.join(work, "sample-app")
os.makedirs(cwd, exist_ok=True)
base = 1766633000.0

def write(rel, rows, mtime):
    path = os.path.join(projects, rel)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        for r in rows:
            f.write(json.dumps(r, ensure_ascii=False) + "\n")
    os.utime(path, (mtime, mtime))
    return path

def user(text, cwd_, ts="2026-12-25T06:10:00.000Z", blocks=None):
    content = blocks if blocks is not None else text
    return {"type": "user", "cwd": cwd_, "timestamp": ts,
            "message": {"role": "user", "content": content}}

def assistant(blocks, cwd_=None, ts="2026-12-25T06:10:05.000Z", sidechain=False):
    o = {"type": "assistant", "timestamp": ts,
         "message": {"role": "assistant", "content": blocks}}
    if cwd_:
        o["cwd"] = cwd_
    if sidechain:
        o["isSidechain"] = True
    return o

# 1) project-a — 오래된 세션
write("project-a/session-old.jsonl", [
    user("첫 질문", "/tmp/proj-a", "2026-12-24T01:00:00.000Z"),
    assistant([{"type": "text", "text": "오래된 응답"}], "/tmp/proj-a", "2026-12-24T01:00:05.000Z"),
], base - 300)

# 2) project-b — 가장 최근 main 세션.
#    마지막 main assistant 텍스트 뒤에 tool_use 줄, sidechain assistant, tool_result 줄이 잇따른다.
write("project-b/session-new.jsonl", [
    user("이거 진행해줘", cwd, "2026-12-25T06:10:00.000Z"),
    assistant([
        {"type": "thinking", "thinking": "생각 중..."},
        {"type": "text", "text": "마지막 텍스트 블록입니다."},
    ], cwd, "2026-12-25T06:10:05.000Z"),
    assistant([
        {"type": "tool_use", "name": "Bash", "input": {"command": "ls"}},
    ], cwd, "2026-12-25T06:10:06.000Z"),
    assistant([{"type": "text", "text": "사이드체인 텍스트는 무시"}], cwd, "2026-12-25T06:10:07.000Z", sidechain=True),
    user("tool result", cwd, "2026-12-25T06:10:08.000Z",
         blocks=[{"type": "tool_result", "tool_use_id": "t1", "content": "ok"}]),
], base)

# 3) subagents 파일 — mtime 은 가장 최신이지만 main 세션이 우선 선택돼야 한다.
write("project-b/session-new/subagents/agent-1.jsonl", [
    assistant([{"type": "text", "text": "SUBAGENT TEXT"}], cwd, "2026-12-25T06:10:09.000Z"),
], base + 100)

# 4) project-c — 아주 긴 응답 (잘라내기)
long_text = "시작" + ("가" * 4500) + "끝부분표시"
write("project-c/session-long.jsonl", [
    assistant([{"type": "text", "text": long_text}], "/tmp/proj-c", "2026-12-25T06:00:00.000Z"),
], base - 200)

# 5) project-d — Slack mrkdwn 특수문자
write("project-d/session-escape.jsonl", [
    assistant([{"type": "text", "text": "코드 <script>alert(\"x\")</script> & <@U12345> 그리고 <!channel>"}],
              "/tmp/proj-d", "2026-12-25T05:00:00.000Z"),
], base - 100)

# 6) project-e — 아직 어시스턴트 응답 없는 세션
write("project-e/session-noanswer.jsonl", [
    user("방금 보낸 질문", "/tmp/proj-e", "2026-12-25T04:00:00.000Z"),
], base - 50)

# 7) 한 줄이 깨진 JSONL 이 섞여 있어도 계속 동작해야 한다.
path = os.path.join(projects, "project-f/session-broken.jsonl")
os.makedirs(os.path.dirname(path), exist_ok=True)
with open(path, "w", encoding="utf-8") as f:
    f.write("{broken json line\n")
    f.write(json.dumps(assistant([{"type": "text", "text": "깨진 줄 뒤의 응답"}], "/tmp/proj-f")) + "\n")
os.utime(path, (base - 400, base - 400))
PY

# ---------------------------------------------------------------------------
# 1. bash -n 문법 검사
# ---------------------------------------------------------------------------
printf '\n[1] bash -n 문법 검사\n'
for s in "$SEND" "$CONT" "$INSTALL" "$SEND_TEAMS" "$INSTALL_TEAMS" "$0"; do
  if bash -n "$s" 2>"$TMP/syntax.err"; then ok "bash -n $(basename "$s")"; else ng "bash -n $(basename "$s")" "$(cat "$TMP/syntax.err")"; fi
done
if python3 -m py_compile "$PY" 2>"$TMP/pyc.err"; then ok "py_compile claude_logs.py"; else ng "py_compile claude_logs.py" "$(cat "$TMP/pyc.err")"; fi

# ---------------------------------------------------------------------------
# 2. latest 선택 (subagents 제외)
# ---------------------------------------------------------------------------
printf '\n[2] 최신 로그 선택\n'
latest="$(python3 "$PY" latest "$PROJECTS")"
assert_eq "가장 최근 main 세션 선택 (subagents 제외)" "$latest" "$PROJECTS/project-b/session-new.jsonl"

# ---------------------------------------------------------------------------
# 3. message 추출
# ---------------------------------------------------------------------------
printf '\n[3] 마지막 어시스턴트 텍스트 추출\n'
msg="$(python3 "$PY" message "$PROJECTS/project-b/session-new.jsonl" 3800)"
assert_contains "헤더 [claude log] + 프로젝트 이름" "$msg" "[claude log] sample-app · "
assert_contains "마지막 main 텍스트 블록" "$msg" "마지막 텍스트 블록입니다."
assert_not_contains "tool_use 줄은 건너뜀" "$msg" "tool_use"
assert_not_contains "sidechain 텍스트는 건너뜀" "$msg" "사이드체인 텍스트는 무시"
assert_not_contains "thinking 블록은 보내지 않음" "$msg" "생각 중"

# ---------------------------------------------------------------------------
# 4. 잘라내기 (4000자 안팎, 뒤쪽 보존)
# ---------------------------------------------------------------------------
printf '\n[4] 4,000자 안팎 잘라내기\n'
longmsg="$(python3 "$PY" message "$PROJECTS/project-c/session-long.jsonl" 3800)"
longlen="$(python3 -c 'import sys; print(len(sys.stdin.read().rstrip("\n")))' <<< "$longmsg")"
if [ "$longlen" -le 4000 ] && [ "$longlen" -ge 3600 ]; then ok "길이 ${longlen}자 (<=4000)"; else ng "길이 ${longlen}자" "3600~4000 기대"; fi
assert_contains "생략 안내" "$longmsg" "생략"
assert_contains "뒤쪽 끝부분 보존" "$longmsg" "끝부분표시"
assert_not_contains "앞쪽 시작 부분은 잘림" "$longmsg" "시작가가가"

# ---------------------------------------------------------------------------
# 5. Slack mrkdwn 이스케이프
# ---------------------------------------------------------------------------
printf '\n[5] Slack mrkdwn 이스케이프\n'
escmsg="$(python3 "$PY" message "$PROJECTS/project-d/session-escape.jsonl" 3800)"
assert_contains "& 이스케이프" "$escmsg" "&amp;"
assert_contains "< 이스케이프" "$escmsg" "&lt;script&gt;"
assert_contains "멘션 형태도 이스케이프" "$escmsg" "&lt;@U12345&gt;"
assert_not_contains "원문 <@U12345> 없음" "$escmsg" "<@U12345>"
assert_not_contains "<!channel> 없음" "$escmsg" "<!channel>"

# ---------------------------------------------------------------------------
# 6. 응답 없는 세션 / 깨진 줄
# ---------------------------------------------------------------------------
printf '\n[6] 응답 없는 세션·깨진 줄\n'
noans="$(python3 "$PY" message "$PROJECTS/project-e/session-noanswer.jsonl" 3800)"
assert_contains "응답 없음 안내" "$noans" "아직 어시스턴트 텍스트 응답이 없습니다"
broken="$(python3 "$PY" message "$PROJECTS/project-f/session-broken.jsonl" 3800)"
assert_contains "깨진 줄 뒤 응답도 읽음" "$broken" "깨진 줄 뒤의 응답"

# ---------------------------------------------------------------------------
# 7. cwd
# ---------------------------------------------------------------------------
printf '\n[7] cwd 추출\n'
gotcwd="$(python3 "$PY" cwd "$PROJECTS/project-b/session-new.jsonl")"
assert_eq "세션 cwd" "$gotcwd" "$WORK/sample-app"

# ---------------------------------------------------------------------------
# 8. send-claude-log.sh --dry-run
# ---------------------------------------------------------------------------
printf '\n[8] send-claude-log.sh --dry-run\n'
DRY="$(unset MACBLE_SLACK_TOKEN; MACBLE_CLAUDE_PROJECTS_DIR="$PROJECTS" MACBLE_NO_NOTIFY=1 bash "$SEND" --dry-run)"
EXPECT="$(python3 "$PY" message "$PROJECTS/project-b/session-new.jsonl" 3800)"
assert_eq "--dry-run == claude_logs.py message" "$DRY" "$EXPECT"
assert_contains "헤더 포함" "$DRY" "[claude log] sample-app"

# --file 지정
DRY_FILE="$(MACBLE_NO_NOTIFY=1 bash "$SEND" --dry-run --file "$PROJECTS/project-d/session-escape.jsonl")"
assert_contains "--file 지정 동작" "$DRY_FILE" "&lt;script&gt;"

# --max-chars 지정
DRY_SMALL="$(MACBLE_NO_NOTIFY=1 bash "$SEND" --dry-run --file "$PROJECTS/project-c/session-long.jsonl" --max-chars 500)"
smalllen="$(python3 -c 'import sys; print(len(sys.stdin.read().rstrip("\n")))' <<< "$DRY_SMALL")"
if [ "$smalllen" -le 600 ]; then ok "--max-chars 500 반영 (${smalllen}자)"; else ng "--max-chars 500" "${smalllen}자"; fi

# ---------------------------------------------------------------------------
# 9. 토큰 없음 오류
# ---------------------------------------------------------------------------
printf '\n[9] 토큰 없을 때 안내\n'
OUT_ERR="$(env -u MACBLE_SLACK_TOKEN MACBLE_SLACK_ENV="$TMP/no-such.env" MACBLE_STATE_DIR="$TMP/state" MACBLE_NO_NOTIFY=1 MACBLE_CLAUDE_PROJECTS_DIR="$PROJECTS" bash "$SEND" 2>&1)"
RC_ERR=$?
if [ "$RC_ERR" -ne 0 ]; then ok "토큰 없으면 0 이 아닌 종료코드 ($RC_ERR)"; else ng "토큰 없으면 실패해야 함" "rc=$RC_ERR"; fi
assert_contains "안내 문구" "$OUT_ERR" "Slack 토큰이 없습니다"

# 잘못된 토큰 형식
OUT_BAD="$(env MACBLE_SLACK_TOKEN="xoxb-여기에_뜻밖" MACBLE_SLACK_ENV="$TMP/no-such.env" MACBLE_STATE_DIR="$TMP/state" MACBLE_NO_NOTIFY=1 MACBLE_CLAUDE_PROJECTS_DIR="$PROJECTS" bash "$SEND" 2>&1)"
RC_BAD=$?
if [ "$RC_BAD" -ne 0 ]; then ok "잘못된 토큰 형식 거부 ($RC_BAD)"; else ng "잘못된 토큰 형식" "rc=$RC_BAD"; fi
assert_contains "형식 안내" "$OUT_BAD" "토큰 형식이 아닙니다"

# ---------------------------------------------------------------------------
# 10. 가짜 curl 로 성공/실패 응답 처리
# ---------------------------------------------------------------------------
printf '\n[10] Slack 응답 확인 (가짜 curl)\n'
FAKE_CURL="$TMP/fake-curl"
cat > "$FAKE_CURL" <<'EOF'
#!/bin/bash
cp "$1" "$FAKE_CAPTURE"
if [ -n "${FAKE_CURL_RESPONSE:-}" ]; then printf '%s' "$FAKE_CURL_RESPONSE"; else printf '%s' '{"ok":true,"ts":"1700000000.000100","channel":"C0CVBMWSUKV"}'; fi
EOF
chmod +x "$FAKE_CURL"

mkdir -p "$TMP/state"
OUT_OK="$(env MACBLE_SLACK_TOKEN=xoxb-test-123456-abcdef MACBLE_TEST_CURL="$FAKE_CURL" FAKE_CAPTURE="$TMP/sent.txt" MACBLE_STATE_DIR="$TMP/state" MACBLE_NO_NOTIFY=1 MACBLE_CLAUDE_PROJECTS_DIR="$PROJECTS" bash "$SEND" 2>&1)"
assert_contains "ok:true → OK" "$OUT_OK" "OK ts=1700000000.000100"
assert_eq "보낸 본문 == 메시지" "$(cat "$TMP/sent.txt")" "$EXPECT"
assert_contains "상태 로그에 OK 기록" "$(cat "$TMP/state/send-claude-log.log" 2>/dev/null || true)" "OK channel=C0CVBMWSUKV"

OUT_FAIL="$(env MACBLE_SLACK_TOKEN=xoxb-test-123456-abcdef MACBLE_TEST_CURL="$FAKE_CURL" FAKE_CAPTURE="$TMP/sent2.txt" FAKE_CURL_RESPONSE='{"ok":false,"error":"not_in_channel"}' MACBLE_STATE_DIR="$TMP/state" MACBLE_NO_NOTIFY=1 MACBLE_CLAUDE_PROJECTS_DIR="$PROJECTS" bash "$SEND" 2>&1)"
RC_FAIL=$?
if [ "$RC_FAIL" -ne 0 ]; then ok "ok:false → 실패 종료 ($RC_FAIL)"; else ng "ok:false 처리" "rc=$RC_FAIL"; fi
assert_contains "Slack 오류 이름 표시" "$OUT_FAIL" "not_in_channel"

# 상태 로그가 성공 시에만 남았는지 확인 (FAIL 은 ERROR 로 남음)
assert_contains "실패도 상태 로그에 남음" "$(cat "$TMP/state/send-claude-log.log" 2>/dev/null || true)" "ERROR Slack 전송 실패 — Slack 오류: not_in_channel"

# ---------------------------------------------------------------------------
# 11. continue-claude.sh
# ---------------------------------------------------------------------------
printf '\n[11] continue-claude.sh\n'
PRINT_CMD="$(MACBLE_CLAUDE_PROJECTS_DIR="$PROJECTS" MACBLE_STATE_DIR="$TMP/state" MACBLE_NO_NOTIFY=1 bash "$CONT" --print)"
assert_contains "--print: 최신 세션 cwd 로 cd" "$PRINT_CMD" "cd '$WORK/sample-app' &&"
assert_contains "--print: claude --continue" "$PRINT_CMD" "claude --continue"

# 공백·작은따옴표 디렉터리 인용
QUOTE_DIR="$TMP/김 철's 폴더"
mkdir -p "$QUOTE_DIR"
QUOTE_CMD="$(MACBLE_NO_NOTIFY=1 bash "$CONT" --print --dir "$QUOTE_DIR")"
assert_contains "작은따옴표 인용 처리" "$QUOTE_CMD" "cd '$TMP/김 철'\\''s 폴더' &&"

# 가짜 osascript 로 argv·stdin 전달 확인
FAKE_OSA="$TMP/fake-osascript"
cat > "$FAKE_OSA" <<'EOF'
#!/bin/bash
printf '%s' "$2" > "$FAKE_CAPTURE_ARG"
cat > "$FAKE_CAPTURE_STDIN"
exit 0
EOF
chmod +x "$FAKE_OSA"
OUT_CONT="$(env MACBLE_OSASCRIPT="$FAKE_OSA" FAKE_CAPTURE_ARG="$TMP/osa-arg.txt" FAKE_CAPTURE_STDIN="$TMP/osa-stdin.txt" MACBLE_CLAUDE_PROJECTS_DIR="$PROJECTS" MACBLE_STATE_DIR="$TMP/state" MACBLE_NO_NOTIFY=1 bash "$CONT" 2>&1)"
assert_contains "가짜 osascript 실행 OK" "$OUT_CONT" "OK Terminal 에서 실행"
assert_contains "osascript argv 에 cd 명령" "$(cat "$TMP/osa-arg.txt")" "cd '$WORK/sample-app' && export PATH="
assert_contains "osascript argv 에 claude --continue" "$(cat "$TMP/osa-arg.txt")" "claude --continue"
assert_contains "osascript stdin 에 Terminal do script" "$(cat "$TMP/osa-stdin.txt")" "do script cmd"
assert_contains "상태 로그에 OK" "$(cat "$TMP/state/continue-claude.log" 2>/dev/null || true)" "OK dir=$WORK/sample-app"

# ---------------------------------------------------------------------------
# 12. install-shortcuts.sh (비macOS 허용 모드로 출력만 확인)
# ---------------------------------------------------------------------------
printf '\n[12] install-shortcuts.sh\n'
mkdir -p "$TMP/home"
OUT_INST="$(env HOME="$TMP/home" MACBLE_ALLOW_NON_MAC=1 MACBLE_CLAUDE_PROJECTS_DIR="$PROJECTS" MACBLE_NO_NOTIFY=1 bash "$INSTALL" --no-open 2>&1)"
assert_contains "slack.env 템플릿 생성" "$OUT_INST" "템플릿 생성"
assert_contains "Run Shell Script 줄 (로그)" "$OUT_INST" "/bin/bash '$SEND'"
assert_contains "Run Shell Script 줄 (재개)" "$OUT_INST" "/bin/bash '$CONT'"
assert_contains "키 조합 안내 E" "$OUT_INST" "Ctrl+Option+E"
assert_contains "키 조합 안내 Z" "$OUT_INST" "Ctrl+Option+Z"
assert_contains "Allow Running Scripts 안내" "$OUT_INST" "Allow Running Scripts"
if [ -f "$TMP/home/.macble/slack.env" ]; then ok "slack.env 파일 생성됨"; else ng "slack.env 파일 생성됨"; fi
mode="$(python3 -c 'import os,sys; print("%o" % (os.stat(sys.argv[1]).st_mode & 0o777))' "$TMP/home/.macble/slack.env")"
assert_eq "slack.env 권한 600" "$mode" "600"

# ---------------------------------------------------------------------------
# 13. send-claude-log-teams.sh --dry-run (Adaptive Card JSON)
# ---------------------------------------------------------------------------
printf '\n[13] send-claude-log-teams.sh --dry-run\n'
DRY_T="$(unset MACBLE_TEAMS_WEBHOOK_URL; MACBLE_CLAUDE_PROJECTS_DIR="$PROJECTS" MACBLE_NO_NOTIFY=1 bash "$SEND_TEAMS" --dry-run)"
DRY_T_RC=$?
if [ "$DRY_T_RC" -eq 0 ]; then ok "--dry-run 종료코드 0"; else ng "--dry-run 종료코드" "rc=$DRY_T_RC"; fi

card_check="$(printf '%s' "$DRY_T" | python3 -c '
import json, sys
d = json.load(sys.stdin)
ok = (d.get("type") == "message"
      and isinstance(d.get("attachments"), list) and len(d["attachments"]) == 1
      and d["attachments"][0].get("contentType") == "application/vnd.microsoft.card.adaptive")
c = d["attachments"][0].get("content", {})
ok = ok and c.get("$schema") == "http://adaptivecards.io/schemas/adaptive-card.json"
ok = ok and c.get("type") == "AdaptiveCard" and c.get("version") == "1.2"
body = c.get("body") or []
ok = ok and len(body) == 1 and body[0].get("type") == "TextBlock" and body[0].get("wrap") is True
ok = ok and isinstance(body[0].get("text"), str)
print("STRUCT_OK" if ok else "STRUCT_BAD")
print(body[0].get("text", "") if body else "")
')"
assert_contains "Adaptive Card 구조 (message/attachment/AdaptiveCard 1.2/TextBlock wrap)" "$card_check" "STRUCT_OK"
assert_contains "헤더 [claude log] + 프로젝트 이름" "$card_check" "[claude log] sample-app · "
assert_contains "마지막 어시스턴트 텍스트 포함" "$card_check" "마지막 텍스트 블록입니다."
assert_not_contains "sidechain 텍스트 제외" "$card_check" "사이드체인 텍스트는 무시"
assert_not_contains "thinking 블록 제외" "$card_check" "생각 중"

# --print 는 --dry-run 과 같다
DRY_T_PRINT="$(MACBLE_CLAUDE_PROJECTS_DIR="$PROJECTS" MACBLE_NO_NOTIFY=1 bash "$SEND_TEAMS" --print)"
assert_eq "--print == --dry-run" "$DRY_T_PRINT" "$DRY_T"

# Slack mrkdwn 이스케이프(&amp; 등)를 되돌려 원문 그대로 카드에 담는다
DRY_T_ESC="$(MACBLE_CLAUDE_PROJECTS_DIR="$PROJECTS" MACBLE_NO_NOTIFY=1 bash "$SEND_TEAMS" --dry-run --file "$PROJECTS/project-d/session-escape.jsonl")"
ESC_TEXT="$(printf '%s' "$DRY_T_ESC" | python3 -c 'import json, sys; print(json.load(sys.stdin)["attachments"][0]["content"]["body"][0]["text"].split("\n", 1)[1])')"

assert_eq "카드 텍스트는 원래 문자 그대로 (Slack 이스케이프 없음)" "$ESC_TEXT" '코드 <script>alert("x")</script> & <@U12345> 그리고 <!channel>'
assert_not_contains "Slack 이스케이프(&lt;)가 남지 않음" "$DRY_T_ESC" "&lt;"

# --max-chars 반영
DRY_T_SMALL="$(MACBLE_NO_NOTIFY=1 bash "$SEND_TEAMS" --dry-run --file "$PROJECTS/project-c/session-long.jsonl" --max-chars 500)"
t_small_len="$(printf '%s' "$DRY_T_SMALL" | python3 -c 'import json, sys; d=json.load(sys.stdin); print(len(d["attachments"][0]["content"]["body"][0]["text"]))')"
if [ "$t_small_len" -le 650 ]; then ok "--max-chars 500 반영 (카드 본문 ${t_small_len}자)"; else ng "--max-chars 500" "${t_small_len}자"; fi
assert_contains "긴 응답 뒤쪽 보존" "$DRY_T_SMALL" "끝부분표시"

# ---------------------------------------------------------------------------
# 14. Teams URL 검증 · teams.env 권한
# ---------------------------------------------------------------------------
printf '\n[14] Teams 웹훅 URL 검증과 teams.env\n'
OUT_T_NOURL="$(env -u MACBLE_TEAMS_WEBHOOK_URL MACBLE_TEAMS_ENV="$TMP/no-such-teams.env" MACBLE_STATE_DIR="$TMP/state-teams" MACBLE_NO_NOTIFY=1 MACBLE_CLAUDE_PROJECTS_DIR="$PROJECTS" bash "$SEND_TEAMS" 2>&1)"
RC_T_NOURL=$?
if [ "$RC_T_NOURL" -ne 0 ]; then ok "URL 없으면 0 이 아닌 종료코드 ($RC_T_NOURL)"; else ng "URL 없으면 실패해야 함" "rc=$RC_T_NOURL"; fi
assert_contains "URL 없음 안내" "$OUT_T_NOURL" "Teams 웹훅 URL 이 없습니다"

OUT_T_HTTP="$(env MACBLE_TEAMS_WEBHOOK_URL="http://teams.example.test/hook" MACBLE_TEAMS_ENV="$TMP/no-such-teams.env" MACBLE_STATE_DIR="$TMP/state-teams" MACBLE_NO_NOTIFY=1 MACBLE_CLAUDE_PROJECTS_DIR="$PROJECTS" bash "$SEND_TEAMS" 2>&1)"
RC_T_HTTP=$?
if [ "$RC_T_HTTP" -ne 0 ]; then ok "http:// URL 거부 ($RC_T_HTTP)"; else ng "http:// URL 거부" "rc=$RC_T_HTTP"; fi
assert_contains "https:// 안내" "$OUT_T_HTTP" "https:// 로 시작해야 합니다"

OUT_T_WS="$(env MACBLE_TEAMS_WEBHOOK_URL="https://teams.example.test/a b" MACBLE_TEAMS_ENV="$TMP/no-such-teams.env" MACBLE_STATE_DIR="$TMP/state-teams" MACBLE_NO_NOTIFY=1 MACBLE_CLAUDE_PROJECTS_DIR="$PROJECTS" bash "$SEND_TEAMS" 2>&1)"
RC_T_WS=$?
if [ "$RC_T_WS" -ne 0 ]; then ok "공백 포함 URL 거부 ($RC_T_WS)"; else ng "공백 포함 URL 거부" "rc=$RC_T_WS"; fi
assert_contains "공백 URL 안내" "$OUT_T_WS" "공백·따옴표·역슬래시"

# env 파일 권한 자동 보정 (644 → 600) + dry-run 은 URL 없이도 됨
T_ENV_FILE="$TMP/teams-perm.env"
printf 'MACBLE_TEAMS_WEBHOOK_URL=https://teams.example.test/hook\n' > "$T_ENV_FILE"
chmod 644 "$T_ENV_FILE"
MACBLE_TEAMS_ENV="$T_ENV_FILE" MACBLE_NO_NOTIFY=1 MACBLE_CLAUDE_PROJECTS_DIR="$PROJECTS" bash "$SEND_TEAMS" --dry-run >/dev/null 2>&1
mode_t="$(python3 -c 'import os,sys; print("%o" % (os.stat(sys.argv[1]).st_mode & 0o777))' "$T_ENV_FILE")"
assert_eq "teams.env 권한 자동 600" "$mode_t" "600"

# ---------------------------------------------------------------------------
# 15. 가짜 Teams curl 로 성공/실패 처리 · URL 비노출
# ---------------------------------------------------------------------------
printf '\n[15] Teams 전송 (가짜 curl)\n'
FAKE_T_CURL="$TMP/fake-teams-curl"
cat > "$FAKE_T_CURL" <<'EOF'
#!/bin/bash
printf '%s\n' "$@" > "$FAKE_TEAMS_ARGV"
cat > "$FAKE_TEAMS_CONFIG"
cp "$1" "$FAKE_TEAMS_CARD"
if [ -n "${FAKE_TEAMS_FAIL:-}" ]; then
  echo "curl: (6) Could not resolve host: teams.example.test" >&2
  cat "$FAKE_TEAMS_CONFIG" >&2
  exit "$FAKE_TEAMS_FAIL"
fi
printf '%s\n%s' "${FAKE_TEAMS_BODY:-}" "${FAKE_TEAMS_CODE:-200}"
EOF
chmod +x "$FAKE_T_CURL"

FAKE_TEAMS_URL='https://teams.example.test/powerautomate/workflows/FAKE-WF/triggers/manual/paths/invoke?api-version=1&sig=TEST-SIG-DUMMY-0000123456789'
T_TEAMS_ENV="$TMP/teams-ok.env"
printf 'MACBLE_TEAMS_WEBHOOK_URL=%s\n' "$FAKE_TEAMS_URL" > "$T_TEAMS_ENV"
chmod 600 "$T_TEAMS_ENV"
STATE_T="$TMP/state-teams-ok"

OUT_T_OK="$(env -u MACBLE_TEAMS_WEBHOOK_URL MACBLE_TEAMS_ENV="$T_TEAMS_ENV" MACBLE_TEST_CURL="$FAKE_T_CURL" FAKE_TEAMS_ARGV="$TMP/t-argv.txt" FAKE_TEAMS_CONFIG="$TMP/t-config.txt" FAKE_TEAMS_CARD="$TMP/t-card.json" FAKE_TEAMS_CODE=200 FAKE_TEAMS_BODY='' MACBLE_STATE_DIR="$STATE_T" MACBLE_NO_NOTIFY=1 MACBLE_CLAUDE_PROJECTS_DIR="$PROJECTS" bash "$SEND_TEAMS" 2>&1)"
RC_T_OK=$?
if [ "$RC_T_OK" -eq 0 ]; then ok "http 200 → 종료코드 0"; else ng "http 200 종료코드" "rc=$RC_T_OK out=$OUT_T_OK"; fi
assert_contains "OK http=200 출력" "$OUT_T_OK" "OK http=200"
assert_eq "보낸 카드 == --dry-run JSON" "$(cat "$TMP/t-card.json")" "$(printf '%s' "$DRY_T" | tr -d '\n')"
assert_eq "URL 은 curl 설정(stdin)으로만 전달" "$(cat "$TMP/t-config.txt")" "url = \"$FAKE_TEAMS_URL\""
case "$(cat "$TMP/t-argv.txt")" in
  */card.json) ok "argv 는 카드 파일 경로 하나뿐 (URL 없음)" ;;
  *) ng "argv 는 카드 파일 경로 하나뿐" "$(cat "$TMP/t-argv.txt")" ;;
esac
assert_not_contains "argv 에 호스트 없음" "$(cat "$TMP/t-argv.txt")" "teams.example.test"
assert_not_contains "성공 출력에 URL 없음" "$OUT_T_OK" "TEST-SIG-DUMMY"
assert_contains "상태 로그에 OK http=200" "$(cat "$STATE_T/send-claude-log-teams.log" 2>/dev/null || true)" "OK http=200"
assert_not_contains "상태 로그에 URL 없음" "$(cat "$STATE_T/send-claude-log-teams.log" 2>/dev/null || true)" "TEST-SIG-DUMMY"
assert_not_contains "상태 로그에 호스트 없음" "$(cat "$STATE_T/send-claude-log-teams.log" 2>/dev/null || true)" "teams.example.test"

# HTTP 오류 (응답 본문에 호스트·sig 값이 섞여 와도 마스킹)
OUT_T_500="$(env -u MACBLE_TEAMS_WEBHOOK_URL MACBLE_TEAMS_ENV="$T_TEAMS_ENV" MACBLE_TEST_CURL="$FAKE_T_CURL" FAKE_TEAMS_ARGV="$TMP/t-argv2.txt" FAKE_TEAMS_CONFIG="$TMP/t-config2.txt" FAKE_TEAMS_CARD="$TMP/t-card2.json" FAKE_TEAMS_CODE=500 FAKE_TEAMS_BODY='upstream error host=teams.example.test sig=TEST-SIG-DUMMY-0000123456789' MACBLE_STATE_DIR="$STATE_T" MACBLE_NO_NOTIFY=1 MACBLE_CLAUDE_PROJECTS_DIR="$PROJECTS" bash "$SEND_TEAMS" 2>&1)"
RC_T_500=$?
if [ "$RC_T_500" -ne 0 ]; then ok "http 500 → 실패 종료 ($RC_T_500)"; else ng "http 500 처리" "rc=$RC_T_500"; fi
assert_contains "http 코드 표시" "$OUT_T_500" "Teams 전송 실패 http=500"
assert_not_contains "오류 출력에 호스트 없음" "$OUT_T_500" "teams.example.test"
assert_not_contains "오류 출력에 sig 없음" "$OUT_T_500" "TEST-SIG-DUMMY"
assert_not_contains "오류 로그에 URL 없음" "$(cat "$STATE_T/send-claude-log-teams.log" 2>/dev/null || true)" "TEST-SIG-DUMMY"
assert_contains "실패도 상태 로그에 남음" "$(cat "$STATE_T/send-claude-log-teams.log" 2>/dev/null || true)" "ERROR Teams 전송 실패 http=500"

# curl 자체 실패 (stderr 에 URL 이 찍혀도 마스킹)
OUT_T_CURLFAIL="$(env -u MACBLE_TEAMS_WEBHOOK_URL MACBLE_TEAMS_ENV="$T_TEAMS_ENV" MACBLE_TEST_CURL="$FAKE_T_CURL" FAKE_TEAMS_ARGV="$TMP/t-argv3.txt" FAKE_TEAMS_CONFIG="$TMP/t-config3.txt" FAKE_TEAMS_CARD="$TMP/t-card3.json" FAKE_TEAMS_FAIL=7 MACBLE_STATE_DIR="$STATE_T" MACBLE_NO_NOTIFY=1 MACBLE_CLAUDE_PROJECTS_DIR="$PROJECTS" bash "$SEND_TEAMS" 2>&1)"
RC_T_CURLFAIL=$?
if [ "$RC_T_CURLFAIL" -ne 0 ]; then ok "curl 실패 → 실패 종료 ($RC_T_CURLFAIL)"; else ng "curl 실패 처리" "rc=$RC_T_CURLFAIL"; fi
assert_contains "curl 종료코드 안내" "$OUT_T_CURLFAIL" "Teams 요청 실패 (curl exit 7)"
assert_not_contains "curl 실패 출력에 URL 없음" "$OUT_T_CURLFAIL" "TEST-SIG-DUMMY"
assert_not_contains "curl 실패 출력에 호스트 없음" "$OUT_T_CURLFAIL" "teams.example.test"
assert_contains "호스트 마스킹" "$OUT_T_CURLFAIL" "<webhook-host>"
assert_not_contains "curl 실패 로그에 URL 없음" "$(cat "$STATE_T/send-claude-log-teams.log" 2>/dev/null || true)" "TEST-SIG-DUMMY"

# ---------------------------------------------------------------------------
# 16. install-teams-log.sh (가짜 curl 로 저장소 파일 복사)
# ---------------------------------------------------------------------------
printf '\n[16] install-teams-log.sh\n'
OUT_T_NOMAC="$(env -u MACBLE_ALLOW_NON_MAC HOME="$TMP/home-teams-nomac" bash "$INSTALL_TEAMS" --no-open 2>&1)"
RC_T_NOMAC=$?
if [ "$RC_T_NOMAC" -ne 0 ]; then ok "비macOS 에서 거부 ($RC_T_NOMAC)"; else ng "비macOS 거부" "rc=$RC_T_NOMAC"; fi
assert_contains "macOS 전용 안내" "$OUT_T_NOMAC" "macOS 전용"

FAKEBIN_T="$TMP/fakebin-teams"
mkdir -p "$FAKEBIN_T"
cat > "$FAKEBIN_T/curl" <<'EOF'
#!/bin/bash
out=""
url=""
while [ $# -gt 0 ]; do
  case "$1" in
    -o) out="$2"; shift 2 ;;
    -*) shift ;;
    *) url="$1"; shift ;;
  esac
done
name="${url##*/}"
src="${FAKE_SRC_DIR:?}/$name"
if [ ! -f "$src" ]; then echo "fake-curl: not found ($url)" >&2; exit 22; fi
printf '%s\n' "$url" >> "${FAKE_CURL_LOG:-/dev/null}"
if [ -n "$out" ]; then cat "$src" > "$out"; else cat "$src"; fi
EOF
chmod +x "$FAKEBIN_T/curl"

HOME_T="$TMP/home-teams"
mkdir -p "$HOME_T"
OUT_T_INST="$(env PATH="$FAKEBIN_T:$PATH" FAKE_SRC_DIR="$SCRIPT_DIR" FAKE_CURL_LOG="$TMP/t-curl.log" HOME="$HOME_T" MACBLE_ALLOW_NON_MAC=1 MACBLE_CLAUDE_PROJECTS_DIR="$PROJECTS" MACBLE_NO_NOTIFY=1 bash "$INSTALL_TEAMS" --no-open 2>&1)"
RC_T_INST=$?
if [ "$RC_T_INST" -eq 0 ]; then ok "설치 스크립트 종료코드 0"; else ng "설치 스크립트 종료코드" "rc=$RC_T_INST"; fi
assert_contains "claude_logs.py 내려받음" "$OUT_T_INST" "claude_logs.py"
assert_contains "send-claude-log-teams.sh 내려받음" "$OUT_T_INST" "send-claude-log-teams.sh (실행 권한 +x)"
assert_contains "teams.env 템플릿 생성" "$OUT_T_INST" "템플릿 생성 (권한 600)"
assert_contains "dry-run 점검 성공 안내" "$OUT_T_INST" "Adaptive Card JSON 생성 확인"
assert_contains "Shortcuts 실행 한 줄" "$OUT_T_INST" '/bin/bash "$HOME/.macble/send-claude-log-teams.sh"'
assert_contains "Allow Running Scripts 안내" "$OUT_T_INST" "Allow Running Scripts"
assert_contains "pbpaste 저장 명령 안내" "$OUT_T_INST" "pbpaste"
if [ -f "$HOME_T/.macble/claude_logs.py" ] && [ -f "$HOME_T/.macble/send-claude-log-teams.sh" ]; then ok "~/.macble 에 두 파일 존재"; else ng "~/.macble 파일 존재"; fi
if [ -x "$HOME_T/.macble/send-claude-log-teams.sh" ]; then ok "send-claude-log-teams.sh 실행 권한"; else ng "send-claude-log-teams.sh 실행 권한"; fi
if cmp -s "$HOME_T/.macble/claude_logs.py" "$SCRIPT_DIR/claude_logs.py" && cmp -s "$HOME_T/.macble/send-claude-log-teams.sh" "$SCRIPT_DIR/send-claude-log-teams.sh"; then ok "내려받은 파일 == 저장소 원본"; else ng "내려받은 파일 내용"; fi
mode_dir="$(python3 -c 'import os,sys; print("%o" % (os.stat(sys.argv[1]).st_mode & 0o777))' "$HOME_T/.macble")"
assert_eq "~/.macble 권한 700" "$mode_dir" "700"
mode_tenv="$(python3 -c 'import os,sys; print("%o" % (os.stat(sys.argv[1]).st_mode & 0o777))' "$HOME_T/.macble/teams.env")"
assert_eq "teams.env 권한 600" "$mode_tenv" "600"
assert_contains "teams.env 템플릿 내용" "$(cat "$HOME_T/.macble/teams.env")" "MACBLE_TEAMS_WEBHOOK_URL="
assert_contains "raw URL 2개 요청" "$(cat "$TMP/t-curl.log")" "claude_logs.py"
assert_contains "raw URL base" "$(cat "$TMP/t-curl.log")" "https://raw.githubusercontent.com/hoonyplus/mac-android-bluetooth/main/mac/send-claude-log-teams.sh"

# 이미 있는 teams.env 는 덮어쓰지 않고 권한만 600 으로
HOME_T2="$TMP/home-teams2"
mkdir -p "$HOME_T2/.macble"
printf 'MACBLE_TEAMS_WEBHOOK_URL=https://keep.example.test/hook\n# 내 설정\n' > "$HOME_T2/.macble/teams.env"
chmod 644 "$HOME_T2/.macble/teams.env"
OUT_T_INST2="$(env PATH="$FAKEBIN_T:$PATH" FAKE_SRC_DIR="$SCRIPT_DIR" FAKE_CURL_LOG="$TMP/t-curl2.log" HOME="$HOME_T2" MACBLE_ALLOW_NON_MAC=1 MACBLE_CLAUDE_PROJECTS_DIR="$PROJECTS" MACBLE_NO_NOTIFY=1 bash "$INSTALL_TEAMS" --no-open 2>&1)"
assert_contains "기존 teams.env 유지 안내" "$OUT_T_INST2" "내용은 덮어쓰지 않음"
assert_contains "기존 teams.env 내용 보존" "$(cat "$HOME_T2/.macble/teams.env")" "https://keep.example.test/hook"
mode_tenv2="$(python3 -c 'import os,sys; print("%o" % (os.stat(sys.argv[1]).st_mode & 0o777))' "$HOME_T2/.macble/teams.env")"
assert_eq "기존 teams.env 권한 600 보정" "$mode_tenv2" "600"

# Claude 로그 폴더가 없어도 설치는 계속
HOME_T3="$TMP/home-teams3"
mkdir -p "$HOME_T3"
OUT_T_INST3="$(env PATH="$FAKEBIN_T:$PATH" FAKE_SRC_DIR="$SCRIPT_DIR" FAKE_CURL_LOG="$TMP/t-curl3.log" HOME="$HOME_T3" MACBLE_ALLOW_NON_MAC=1 MACBLE_CLAUDE_PROJECTS_DIR="$TMP/no-such-projects" MACBLE_NO_NOTIFY=1 bash "$INSTALL_TEAMS" --no-open 2>&1)"
RC_T_INST3=$?
if [ "$RC_T_INST3" -eq 0 ]; then ok "로그 폴더 없어도 설치 계속 (종료코드 0)"; else ng "로그 폴더 없음 설치 계속" "rc=$RC_T_INST3"; fi
assert_contains "로그 폴더 없음 안내" "$OUT_T_INST3" "Claude Code 로그 폴더가 아직 없습니다"

# 다운로드 실패는 실패로 끝난다
HOME_T4="$TMP/home-teams4"
mkdir -p "$HOME_T4"
OUT_T_INST4="$(env PATH="$FAKEBIN_T:$PATH" FAKE_SRC_DIR="$TMP/no-such-src" FAKE_CURL_LOG="$TMP/t-curl4.log" HOME="$HOME_T4" MACBLE_ALLOW_NON_MAC=1 MACBLE_NO_NOTIFY=1 bash "$INSTALL_TEAMS" --no-open 2>&1)"
RC_T_INST4=$?
if [ "$RC_T_INST4" -ne 0 ]; then ok "다운로드 실패 → 실패 종료 ($RC_T_INST4)"; else ng "다운로드 실패 처리" "rc=$RC_T_INST4"; fi
assert_contains "다운로드 실패 안내" "$OUT_T_INST4" "내려받지 못했습니다"

# ---------------------------------------------------------------------------
# 결과
# ---------------------------------------------------------------------------
printf '\n결과: PASS %d, FAIL %d\n' "$PASS" "$FAIL"
[ "$FAIL" -eq 0 ]
