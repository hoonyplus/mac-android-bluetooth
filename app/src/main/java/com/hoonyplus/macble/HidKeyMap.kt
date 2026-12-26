package com.hoonyplus.macble

/**
 * USB HID 키보드의 수정키(Modifier) 비트 값.
 * 입력 리포트 1바이트(Modifier)의 비트와 1:1로 대응한다.
 */
object HidModifier {
    const val NONE = 0x00
    const val CTRL = 0x01        // Left Ctrl
    const val SHIFT = 0x02       // Left Shift
    const val ALT = 0x04         // Left Alt (macOS Option)
    const val GUI = 0x08         // Left GUI (macOS Command)
    const val RIGHT_CTRL = 0x10
    const val RIGHT_SHIFT = 0x20
    const val RIGHT_ALT = 0x40
    const val RIGHT_GUI = 0x80
}

/** HID 키보드로 보낼 키 하나: 수정키 조합 + Usage ID. */
data class KeyStroke(val modifier: Int, val keyCode: Int)

/** 문자열을 HID 키 입력 열로 바꾼 결과. skipped* 는 HID(US 배열)로 보낼 수 없어 건너뛴 문자. */
data class TypingPlan(
    val strokes: List<KeyStroke>,
    val skippedCount: Int,
    val skippedChars: String
)

/**
 * USB HID 키보드 스캔코드 매핑.
 *
 * USB HID 키보드는 하드웨어 키 위치(Usage ID)만 보내므로, 맥북 입력 소스가
 * 영문(ABC)일 때 US 배열 매핑이 그대로 영문/숫자/기호가 된다.
 *
 * v0.2.6 부터 한글 음절(U+AC00~U+D7A3)과 호환 자모도 지원한다. 맥북 입력 소스가
 * **한국어 두벌식**일 때 QWERTY 키 위치 전송으로 한글이 조합되도록 두벌식
 * 자모 → 키 위치 매핑을 사용한다(겹모음·겹받침·Shift 조합 포함). 다만 입력 소스는
 * 하나만 활성되므로 영문/기호는 ABC, 한글은 한국어 두벌식일 때 각각 정확히 입력된다.
 */
object HidKeyMap {
    // Usage ID (Keyboard/Keypad page 0x07)
    const val KEY_ENTER = 0x28
    const val KEY_ESC = 0x29
    const val KEY_BACKSPACE = 0x2A
    const val KEY_TAB = 0x2B
    const val KEY_SPACE = 0x2C
    const val KEY_DELETE = 0x4C
    const val KEY_INSERT = 0x49
    const val KEY_HOME = 0x4A
    const val KEY_PAGE_UP = 0x4B
    const val KEY_END = 0x4D
    const val KEY_PAGE_DOWN = 0x4E
    const val KEY_RIGHT = 0x4F
    const val KEY_LEFT = 0x50
    const val KEY_DOWN = 0x51
    const val KEY_UP = 0x52

    private const val KEY_A = 0x04
    private const val KEY_1 = 0x1E

    /** US 배열 문자 → 키 입력. */
    private val charTable: Map<Char, KeyStroke> = buildMap {
        // a-z (0x04 ~ 0x1D), 대문자는 Shift 조합
        "abcdefghijklmnopqrstuvwxyz".forEachIndexed { index, c ->
            val code = KEY_A + index
            put(c, KeyStroke(HidModifier.NONE, code))
            put(c.uppercaseChar(), KeyStroke(HidModifier.SHIFT, code))
        }
        // 1-9, 0 (0x1E ~ 0x27)
        "1234567890".forEachIndexed { index, c ->
            put(c, KeyStroke(HidModifier.NONE, KEY_1 + index))
        }
        // Shift + 숫자
        put('!', KeyStroke(HidModifier.SHIFT, KEY_1 + 0))
        put('@', KeyStroke(HidModifier.SHIFT, KEY_1 + 1))
        put('#', KeyStroke(HidModifier.SHIFT, KEY_1 + 2))
        put('$', KeyStroke(HidModifier.SHIFT, KEY_1 + 3))
        put('%', KeyStroke(HidModifier.SHIFT, KEY_1 + 4))
        put('^', KeyStroke(HidModifier.SHIFT, KEY_1 + 5))
        put('&', KeyStroke(HidModifier.SHIFT, KEY_1 + 6))
        put('*', KeyStroke(HidModifier.SHIFT, KEY_1 + 7))
        put('(', KeyStroke(HidModifier.SHIFT, KEY_1 + 8))
        put(')', KeyStroke(HidModifier.SHIFT, KEY_1 + 9))

        // 기호
        put(' ', KeyStroke(HidModifier.NONE, KEY_SPACE))
        put('-', KeyStroke(HidModifier.NONE, 0x2D))
        put('_', KeyStroke(HidModifier.SHIFT, 0x2D))
        put('=', KeyStroke(HidModifier.NONE, 0x2E))
        put('+', KeyStroke(HidModifier.SHIFT, 0x2E))
        put('[', KeyStroke(HidModifier.NONE, 0x2F))
        put('{', KeyStroke(HidModifier.SHIFT, 0x2F))
        put(']', KeyStroke(HidModifier.NONE, 0x30))
        put('}', KeyStroke(HidModifier.SHIFT, 0x30))
        put('\\', KeyStroke(HidModifier.NONE, 0x31))
        put('|', KeyStroke(HidModifier.SHIFT, 0x31))
        put(';', KeyStroke(HidModifier.NONE, 0x33))
        put(':', KeyStroke(HidModifier.SHIFT, 0x33))
        put('\'', KeyStroke(HidModifier.NONE, 0x34))
        put('"', KeyStroke(HidModifier.SHIFT, 0x34))
        put('`', KeyStroke(HidModifier.NONE, 0x35))
        put('~', KeyStroke(HidModifier.SHIFT, 0x35))
        put(',', KeyStroke(HidModifier.NONE, 0x36))
        put('<', KeyStroke(HidModifier.SHIFT, 0x36))
        put('.', KeyStroke(HidModifier.NONE, 0x37))
        put('>', KeyStroke(HidModifier.SHIFT, 0x37))
        put('/', KeyStroke(HidModifier.NONE, 0x38))
        put('?', KeyStroke(HidModifier.SHIFT, 0x38))
    }

    /** 단축키 문자열의 마지막 토큰(키 이름) → 키 입력. 대문자 영문은 Shift 없이 소문자 키로 본다. */
    private val namedKeys: Map<String, Int> = mapOf(
        "ENTER" to KEY_ENTER,
        "RETURN" to KEY_ENTER,
        "ESC" to KEY_ESC,
        "ESCAPE" to KEY_ESC,
        "BACKSPACE" to KEY_BACKSPACE,
        "BKSP" to KEY_BACKSPACE,
        "TAB" to KEY_TAB,
        "SPACE" to KEY_SPACE,
        "SPACEBAR" to KEY_SPACE,
        "DELETE" to KEY_DELETE,
        "DEL" to KEY_DELETE,
        "INSERT" to KEY_INSERT,
        "HOME" to KEY_HOME,
        "END" to KEY_END,
        "PAGEUP" to KEY_PAGE_UP,
        "PAGEDOWN" to KEY_PAGE_DOWN,
        "LEFT" to KEY_LEFT,
        "RIGHT" to KEY_RIGHT,
        "UP" to KEY_UP,
        "DOWN" to KEY_DOWN,
        "F1" to 0x3A,
        "F2" to 0x3B,
        "F3" to 0x3C,
        "F4" to 0x3D,
        "F5" to 0x3E,
        "F6" to 0x3F,
        "F7" to 0x40,
        "F8" to 0x41,
        "F9" to 0x42,
        "F10" to 0x43,
        "F11" to 0x44,
        "F12" to 0x45
    )

    private val modifierNames: Map<String, Int> = mapOf(
        "CMD" to HidModifier.GUI,
        "COMMAND" to HidModifier.GUI,
        "META" to HidModifier.GUI,
        "GUI" to HidModifier.GUI,
        "WIN" to HidModifier.GUI,
        "SUPER" to HidModifier.GUI,
        "CTRL" to HidModifier.CTRL,
        "CONTROL" to HidModifier.CTRL,
        "SHIFT" to HidModifier.SHIFT,
        "ALT" to HidModifier.ALT,
        "OPT" to HidModifier.ALT,
        "OPTION" to HidModifier.ALT
    )

    // ── 한글 두벌식 자판 (v0.2.6) ─────────────────────────────────
    // macOS 입력 소스 '한국어 두벌식' 기준 QWERTY 키 위치.

    /** Shift 를 더한 키 입력 (두벌식의 ㄲ·ㄸ·ㅃ·ㅆ·ㅉ, ㅒ·ㅖ). */
    private fun shifted(base: Char): KeyStroke {
        val stroke = charTable.getValue(base)
        return KeyStroke(HidModifier.SHIFT, stroke.keyCode)
    }

    /** 소문자 키 문자들 → 키 입력 열 (예: keys('h', 'k') = ㅘ). */
    private fun keys(vararg chars: Char): List<KeyStroke> = chars.map { charTable.getValue(it) }

    /** 초성·종성 자음 → 두벌식 키. ㄲㄸㅃㅆㅉ 는 Shift 조합. */
    private val hangulConsonantKeys: Map<Char, KeyStroke> = mapOf(
        'ㄱ' to charTable.getValue('r'),
        'ㄲ' to shifted('r'),
        'ㄴ' to charTable.getValue('s'),
        'ㄷ' to charTable.getValue('e'),
        'ㄸ' to shifted('e'),
        'ㄹ' to charTable.getValue('f'),
        'ㅁ' to charTable.getValue('a'),
        'ㅂ' to charTable.getValue('q'),
        'ㅃ' to shifted('q'),
        'ㅅ' to charTable.getValue('t'),
        'ㅆ' to shifted('t'),
        'ㅇ' to charTable.getValue('d'),
        'ㅈ' to charTable.getValue('w'),
        'ㅉ' to shifted('w'),
        'ㅊ' to charTable.getValue('c'),
        'ㅋ' to charTable.getValue('z'),
        'ㅌ' to charTable.getValue('x'),
        'ㅍ' to charTable.getValue('v'),
        'ㅎ' to charTable.getValue('g')
    )

    /** 중성 모음 → 두벌식 키 연속. ㅒ=Shift+ㅐ(o), ㅖ=Shift+ㅔ(p), 겹모음은 두 키. */
    private val hangulVowelKeys: Map<Char, List<KeyStroke>> = mapOf(
        'ㅏ' to keys('k'),
        'ㅐ' to keys('o'),
        'ㅑ' to keys('i'),
        'ㅒ' to listOf(shifted('o')),
        'ㅓ' to keys('j'),
        'ㅔ' to keys('p'),
        'ㅕ' to keys('u'),
        'ㅖ' to listOf(shifted('p')),
        'ㅗ' to keys('h'),
        'ㅘ' to keys('h', 'k'),
        'ㅙ' to keys('h', 'o'),
        'ㅚ' to keys('h', 'l'),
        'ㅛ' to keys('y'),
        'ㅜ' to keys('n'),
        'ㅝ' to keys('n', 'j'),
        'ㅞ' to keys('n', 'p'),
        'ㅟ' to keys('n', 'l'),
        'ㅠ' to keys('b'),
        'ㅡ' to keys('m'),
        'ㅢ' to keys('m', 'l'),
        'ㅣ' to keys('l')
    )

    /** 종성 자음 → 두벌식 키 연속. 겹받침(ㄳ, ㄺ, ㅄ 등)은 두 키로 보낸다. */
    private val hangulFinalKeys: Map<Char, List<KeyStroke>> = mapOf(
        'ㄱ' to keys('r'),
        'ㄲ' to listOf(shifted('r')),
        'ㄳ' to keys('r', 't'),
        'ㄴ' to keys('s'),
        'ㄵ' to keys('s', 'w'),
        'ㄶ' to keys('s', 'g'),
        'ㄷ' to keys('e'),
        'ㄹ' to keys('f'),
        'ㄺ' to keys('f', 'r'),
        'ㄻ' to keys('f', 'a'),
        'ㄼ' to keys('f', 'q'),
        'ㄽ' to keys('f', 't'),
        'ㄾ' to keys('f', 'x'),
        'ㄿ' to keys('f', 'v'),
        'ㅀ' to keys('f', 'g'),
        'ㅁ' to keys('a'),
        'ㅂ' to keys('q'),
        'ㅄ' to keys('q', 't'),
        'ㅅ' to keys('t'),
        'ㅆ' to listOf(shifted('t')),
        'ㅇ' to keys('d'),
        'ㅈ' to keys('w'),
        'ㅊ' to keys('c'),
        'ㅋ' to keys('z'),
        'ㅌ' to keys('x'),
        'ㅍ' to keys('v'),
        'ㅎ' to keys('g')
    )

    private const val HANGUL_FIRST = 0xAC00
    private const val HANGUL_LAST = 0xD7A3
    private const val HANGUL_INITIALS = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
    private const val HANGUL_MEDIALS = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"
    private const val HANGUL_FINALS = "ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"

    /**
     * 한글 음절(초성+중성(+종성))과 호환 자모(ㄱ, ㅏ, ㅙ, ㄳ 등)를 두벌식 키 입력으로 바꾼다.
     * 맥북 IME 가 조합하므로 음절마다 초성 → 중성 → 종성 순서의 자모 키만 보내면 된다.
     * (예: "한" = ㅎ(g) ㅏ(k) ㄴ(s), "값" = ㄱ(r) ㅏ(k) ㅄ(q t)).
     * 한글 음절과 단독 자모가 경계에 붙는 경우(예: "간ㅏ")는 IME 규칙에 따라 조합 결과가
     * 달라질 수 있다 — 받침 ㄴ 뒤의 ㅏ 는 macOS IME 가 다음 음절 초성으로 옮겨 "가나" 로 보일 수 있다.
     */
    private fun hangulStrokes(c: Char): List<KeyStroke>? {
        if (c in HANGUL_FIRST.toChar()..HANGUL_LAST.toChar()) {
            val index = c.code - HANGUL_FIRST
            val initial = index / (21 * 28)
            val medial = (index % (21 * 28)) / 28
            val finalIndex = index % 28
            val out = ArrayList<KeyStroke>(5)
            out.add(hangulConsonantKeys.getValue(HANGUL_INITIALS[initial]))
            out.addAll(hangulVowelKeys.getValue(HANGUL_MEDIALS[medial]))
            if (finalIndex > 0) out.addAll(hangulFinalKeys.getValue(HANGUL_FINALS[finalIndex - 1]))
            return out
        }
        hangulConsonantKeys[c]?.let { return listOf(it) }
        hangulVowelKeys[c]?.let { return it }
        hangulFinalKeys[c]?.let { return it }
        return null
    }

    /**
     * 문자열을 HID 키 입력 열로 변환한다.
     * - '\n' → Enter, "\r\n" → Enter 하나, '\t' → Tab
     * - US 배열 ASCII(영문·숫자·기호) → 해당 키 위치
     * - 한글 음절·호환 자모 → 두벌식 자판 키 위치(맥북 입력 소스 '한국어 두벌식')
     * - 그 밖의 문자(이모지 등)는 건너뛰고 개수를 센다.
     */
    fun textToStrokes(text: String): TypingPlan {
        val strokes = ArrayList<KeyStroke>(text.length)
        val skipped = StringBuilder()
        var skippedCount = 0
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when (c) {
                '\r' -> {
                    if (i + 1 < text.length && text[i + 1] == '\n') {
                        i++ // "\r\n" 은 Enter 하나로 처리
                    }
                    strokes.add(KeyStroke(HidModifier.NONE, KEY_ENTER))
                }
                '\n' -> strokes.add(KeyStroke(HidModifier.NONE, KEY_ENTER))
                '\t' -> strokes.add(KeyStroke(HidModifier.NONE, KEY_TAB))
                else -> {
                    val mapped = charTable[c]
                    if (mapped != null) {
                        strokes.add(mapped)
                    } else {
                        val hangul = hangulStrokes(c)
                        if (hangul != null) {
                            strokes.addAll(hangul)
                        } else {
                            skippedCount++
                            if (skipped.length < 24) skipped.append(c)
                        }
                    }
                }
            }
            i++
        }
        return TypingPlan(strokes, skippedCount, skipped.toString())
    }

    /**
     * v0.3.0: US 배열 ASCII 직접 매핑([charTable])이 가능한 문자인지.
     * 출력 가능한 ASCII(영문·숫자·기호·공백)만 true — 한글·제어문자(줄바꿈·탭)는 false.
     */
    fun supportsAsciiDirect(c: Char): Boolean = charTable.containsKey(c)

    /**
     * ASCII 직접 매핑 (v0.3.0, `!unlock` 전용).
     *
     * [charTable] 의 US 배열 매핑만 사용하고, 한글 두벌식 매핑·줄바꿈/탭 변환·입력 소스 전환(Ctrl+Space)은 하지 않는다.
     * 맥북 입력 소스가 영문(ABC)인 상태를 전제로 한다. 매핑할 수 없는 문자는 건너뛰고 개수를 센다.
     * `!unlock` 은 이 결과를 텍스트 일반 경로(sendText)가 아닌 전용 시퀀스로 보낸다.
     */
    fun asciiDirectStrokes(text: String): TypingPlan {
        val strokes = ArrayList<KeyStroke>(text.length)
        val skipped = StringBuilder()
        var skippedCount = 0
        for (c in text) {
            val mapped = charTable[c]
            if (mapped != null) {
                strokes.add(mapped)
            } else {
                skippedCount++
                if (skipped.length < 24) skipped.append(c)
            }
        }
        return TypingPlan(strokes, skippedCount, skipped.toString())
    }

    /**
     * 단축키 문자열("CMD+K", "CTRL+C", "CMD+SHIFT+Z", "CMD+SPACE", "ESC" 등)을 키 입력으로 바꾼다.
     * 지원 수정키: CMD/COMMAND/META/GUI, CTRL/CONTROL, SHIFT, ALT/OPT/OPTION
     * v0.2.9: 수정키 이름 하나만("SHIFT" 등) 주면 키 코드 0 인 수정키 단독 탭으로 본다.
     */
    fun parseShortcut(spec: String): KeyStroke? {
        val tokens = spec.trim().split("+").map { it.trim() }.filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return null
        var modifier = HidModifier.NONE
        for (i in 0 until tokens.size - 1) {
            val m = modifierNames[tokens[i].uppercase()] ?: return null
            modifier = modifier or m
        }
        val last = tokens.last()
        val base = keyTokenToStroke(last)
            ?: modifierNames[last.uppercase()]?.let { KeyStroke(it, 0) } // 수정키 단독 (v0.2.9, 예: "SHIFT")
            ?: return null
        return KeyStroke(modifier or base.modifier, base.keyCode)
    }

    private fun keyTokenToStroke(token: String): KeyStroke? {
        if (token.length == 1) {
            val c = token[0]
            // 단축키의 대문자 알파벳은 Shift 를 뜻하지 않는다 (CMD+K = Cmd+K).
            if (c in 'A'..'Z') return charTable[c.lowercaseChar()]
            return charTable[c]
        }
        return namedKeys[token.uppercase()]?.let { KeyStroke(HidModifier.NONE, it) }
    }

    /** 8바이트 표준 HID 키보드 입력 리포트: [Modifier, Reserved, Key1..Key6]. */
    fun reportFor(modifier: Int, keyCode: Int): ByteArray {
        val report = ByteArray(8)
        report[0] = (modifier and 0xFF).toByte()
        report[2] = (keyCode and 0xFF).toByte()
        return report
    }
}
