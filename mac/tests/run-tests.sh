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
for s in "$SEND" "$CONT" "$INSTALL" "$0"; do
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
# 결과
# ---------------------------------------------------------------------------
printf '\n결과: PASS %d, FAIL %d\n' "$PASS" "$FAIL"
[ "$FAIL" -eq 0 ]
