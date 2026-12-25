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
 * US 배열(영문 ABC) USB HID 키보드 스캔코드 매핑.
 *
 * USB HID 키보드는 하드웨어 키 위치(Usage ID)만 보내므로, 맥북 입력 소스가
 * 영문(ABC)일 때 이 매핑이 그대로 영문/숫자/기호가 된다. 한글 두벌식 등 다른
 * 배열이 필요하면 이 파일에 별도 매핑(예: 두벌식 자모 → 키 위치)을 추가하면 된다.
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

    /**
     * 문자열을 HID 키 입력 열로 변환한다.
     * - '\n' → Enter, "\r\n" → Enter 하나, '\t' → Tab
     * - US 배열로 표현할 수 없는 문자(한글, 이모지 등)는 건너뛰고 개수를 센다.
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
                        skippedCount++
                        if (skipped.length < 24) skipped.append(c)
                    }
                }
            }
            i++
        }
        return TypingPlan(strokes, skippedCount, skipped.toString())
    }

    /**
     * 단축키 문자열("CMD+K", "CTRL+C", "CMD+SHIFT+Z", "CMD+SPACE", "ESC" 등)을 키 입력으로 바꾼다.
     * 지원 수정키: CMD/COMMAND/META/GUI, CTRL/CONTROL, SHIFT, ALT/OPT/OPTION
     */
    fun parseShortcut(spec: String): KeyStroke? {
        val tokens = spec.trim().split("+").map { it.trim() }.filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return null
        var modifier = HidModifier.NONE
        for (i in 0 until tokens.size - 1) {
            val m = modifierNames[tokens[i].uppercase()] ?: return null
            modifier = modifier or m
        }
        val base = keyTokenToStroke(tokens.last()) ?: return null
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
