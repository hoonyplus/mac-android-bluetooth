#!/usr/bin/env python3
"""MacBLE — Claude Code 로컬 로그(~/.claude/projects/**/*.jsonl) 읽기 도우미.

jq 없이 python3 표준 라이브러리만 사용한다.
send-claude-log.sh / continue-claude.sh 가 호출한다.

CLI:
  claude_logs.py latest <projects_dir>
      ~/.claude/projects 아래에서 가장 최근에 수정된 세션 .jsonl 경로를 출력.
      (subagents/ 안의 파일은 제외하고, 그것밖에 없을 때만 사용)

  claude_logs.py message <jsonl_path> [max_chars]
      Slack 으로 보낼 메시지 텍스트를 출력 (헤더 + 마지막 어시스턴트 텍스트, Slack mrkdwn 이스케이프).

  claude_logs.py cwd <jsonl_path>
      그 세션 로그에 기록된 작업 디렉터리(cwd)를 출력. 없으면 빈 줄.

Claude Code 세션 로그 형식(알려진 범위):
  한 줄에 JSON 하나. type 이 "user"/"assistant"/"summary" 등.
  assistant 줄의 message.content 는 문자열이거나 블록 배열이며,
  블록의 type 은 "text" | "thinking" | "tool_use" 등이다.
  같은 응답의 여러 블록이 여러 줄에 나뉘어 저장될 수 있어서,
  파일 끝에서부터 거꾸로 훑어 처음 만나는 비어 있지 않은 "text" 블록을 마지막 응답으로 본다.
"""
import json
import os
import sys
from datetime import datetime

TAIL_BYTES = 512 * 1024
MESSAGE_TOTAL_LIMIT = 4000
DEFAULT_MAX_CHARS = 3800


# ---------------------------------------------------------------------------
# 파일 찾기
# ---------------------------------------------------------------------------

def is_subagent_path(path):
    parts = os.path.normpath(path).split(os.sep)
    return "subagents" in parts or os.path.basename(path).startswith("agent-")


def find_latest(projects_dir):
    """가장 최근에 수정된 .jsonl 을 찾는다. subagents 파일은 후순위."""
    best_main = None
    best_any = None
    for dirpath, _dirnames, filenames in os.walk(projects_dir):
        for fn in filenames:
            if not fn.endswith(".jsonl"):
                continue
            p = os.path.join(dirpath, fn)
            try:
                if os.path.getsize(p) == 0:
                    continue
                key = (os.path.getmtime(p), p)
            except OSError:
                continue
            if best_any is None or key > best_any:
                best_any = key
            if not is_subagent_path(p) and (best_main is None or key > best_main):
                best_main = key
    pick = best_main or best_any
    return pick[1] if pick else None


# ---------------------------------------------------------------------------
# JSONL 읽기
# ---------------------------------------------------------------------------

def _read_lines(path, tail_bytes=None):
    size = os.path.getsize(path)
    with open(path, "rb") as f:
        if tail_bytes is not None and size > tail_bytes:
            f.seek(size - tail_bytes)
            chunks = f.read().split(b"\n")
            # 첫 조각은 줄 중간에서 잘렸을 수 있으니 버린다.
            chunks = chunks[1:]
        else:
            chunks = f.read().split(b"\n")
    lines = []
    for b in chunks:
        if b.strip():
            lines.append(b.decode("utf-8", "replace"))
    return lines


def _content_blocks(obj):
    msg = obj.get("message")
    if isinstance(msg, dict):
        content = msg.get("content")
        if isinstance(content, str):
            return [{"type": "text", "text": content}]
        if isinstance(content, list):
            return content
    return []


def find_last_assistant_text(lines, allow_sidechain=False):
    """뒤에서부터 훑어 마지막 assistant 'text' 블록을 반환: (text, obj) 또는 (None, None)."""
    for raw in reversed(lines):
        try:
            obj = json.loads(raw)
        except (ValueError, TypeError):
            continue
        if not isinstance(obj, dict) or obj.get("type") != "assistant":
            continue
        if obj.get("isSidechain") and not allow_sidechain:
            continue
        blocks = _content_blocks(obj)
        for block in reversed(blocks):
            if isinstance(block, dict) and block.get("type") == "text":
                text = block.get("text")
                if isinstance(text, str) and text.strip():
                    return text.strip(), obj
    return None, None


def _fmt_local(ts, path):
    if ts:
        try:
            dt = datetime.fromisoformat(str(ts).replace("Z", "+00:00"))
            if dt.tzinfo is None:
                dt = dt.astimezone()
            return dt.astimezone().strftime("%m-%d %H:%M")
        except (ValueError, TypeError, OverflowError):
            pass
    try:
        return datetime.fromtimestamp(os.path.getmtime(path)).strftime("%m-%d %H:%M")
    except OSError:
        return "??-?? ??:??"


def session_meta(path, lines, obj):
    """(프로젝트 이름, 현지 시각 문자열) — obj/줄들에서 cwd·timestamp 를 찾는다."""
    cwd = None
    ts = None
    if isinstance(obj, dict):
        cwd = obj.get("cwd") or None
        ts = obj.get("timestamp") or None
    if not cwd or not ts:
        for raw in reversed(lines):
            try:
                o = json.loads(raw)
            except (ValueError, TypeError):
                continue
            if not isinstance(o, dict):
                continue
            if not cwd and o.get("cwd"):
                cwd = o["cwd"]
            if not ts and o.get("timestamp"):
                ts = o["timestamp"]
            if cwd and ts:
                break
    project = ""
    if cwd:
        project = os.path.basename(os.path.normpath(cwd)) or cwd
    if not project:
        project = os.path.basename(os.path.dirname(os.path.abspath(path))) or "claude"
    return project, _fmt_local(ts, path)


def slack_escape(text):
    """Slack mrkdwn: & < > 를 엔티티로 바꿔 멘션(<@U…>, <!channel>)·링크로 해석되지 않게."""
    return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")


def build_message(path, max_chars=DEFAULT_MAX_CHARS):
    if not os.path.isfile(path):
        raise FileNotFoundError(path)
    lines = _read_lines(path, TAIL_BYTES)
    text, obj = find_last_assistant_text(lines, allow_sidechain=False)
    if text is None:
        text, obj = find_last_assistant_text(lines, allow_sidechain=True)
    if text is None and os.path.getsize(path) > TAIL_BYTES:
        # 마지막 응답이 tail 창보다 앞에 있으면 파일 전체를 다시 본다.
        lines = _read_lines(path)
        text, obj = find_last_assistant_text(lines, allow_sidechain=False)
        if text is None:
            text, obj = find_last_assistant_text(lines, allow_sidechain=True)

    project, when = session_meta(path, lines, obj)
    header = "[claude log] %s · %s" % (project, when)
    header_esc = slack_escape(header)

    try:
        limit = int(max_chars)
    except (TypeError, ValueError):
        limit = DEFAULT_MAX_CHARS
    # 헤더·생략 안내를 포함해 전체가 4,000자 안팎이 되게.
    limit = max(100, min(limit, MESSAGE_TOTAL_LIMIT - len(header_esc) - 80))

    if text is None:
        body = "(아직 어시스턴트 텍스트 응답이 없습니다. 클로드가 아직 작업 중일 수 있습니다.)"
    else:
        text = text.replace("\r\n", "\n").replace("\r", "\n")
        if len(text) > limit:
            omitted = len(text) - limit
            kept = text[-limit:]
            nl = kept.find("\n")
            if nl != -1 and nl < len(kept) - 1:
                kept = kept[nl + 1:]
            kept = kept.lstrip("\n")
            body = "… (앞 %d자 생략, 마지막 %d자)\n%s" % (omitted + (limit - len(kept)), len(kept), kept)
        else:
            body = text

    message = header_esc + "\n" + slack_escape(body)
    return message


def read_cwd(path):
    """세션 로그에 기록된 cwd. 없으면 ''."""
    if not os.path.isfile(path):
        return ""
    lines = _read_lines(path, TAIL_BYTES)
    for raw in reversed(lines):
        try:
            o = json.loads(raw)
        except (ValueError, TypeError):
            continue
        if isinstance(o, dict) and o.get("cwd"):
            return str(o["cwd"])
    if os.path.getsize(path) > TAIL_BYTES:
        for raw in reversed(_read_lines(path)):
            try:
                o = json.loads(raw)
            except (ValueError, TypeError):
                continue
            if isinstance(o, dict) and o.get("cwd"):
                return str(o["cwd"])
    return ""


# ---------------------------------------------------------------------------
# CLI
# ---------------------------------------------------------------------------

def main(argv):
    if len(argv) < 2 or argv[1] in ("-h", "--help"):
        print(__doc__)
        return 0
    cmd = argv[1]

    if cmd == "latest":
        if len(argv) != 3:
            sys.stderr.write("사용법: claude_logs.py latest <projects_dir>\n")
            return 2
        root = argv[2]
        if not os.path.isdir(root):
            sys.stderr.write("로그 폴더가 없습니다: %s\n" % root)
            return 1
        found = find_latest(root)
        if not found:
            sys.stderr.write("%s 에서 .jsonl 로그를 찾지 못했습니다\n" % root)
            return 1
        print(found)
        return 0

    if cmd == "message":
        if len(argv) not in (3, 4):
            sys.stderr.write("사용법: claude_logs.py message <jsonl_path> [max_chars]\n")
            return 2
        max_chars = argv[3] if len(argv) == 4 else DEFAULT_MAX_CHARS
        try:
            msg = build_message(argv[2], max_chars)
        except FileNotFoundError:
            sys.stderr.write("로그 파일이 없습니다: %s\n" % argv[2])
            return 1
        sys.stdout.write(msg + "\n")
        return 0

    if cmd == "cwd":
        if len(argv) != 3:
            sys.stderr.write("사용법: claude_logs.py cwd <jsonl_path>\n")
            return 2
        cwd = read_cwd(argv[2])
        if not cwd:
            return 1
        print(cwd)
        return 0

    sys.stderr.write("알 수 없는 명령: %s\n" % cmd)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv))
