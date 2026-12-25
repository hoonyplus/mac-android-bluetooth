package com.hoonyplus.macble

/**
 * 맥북 입력 소스 종류(추정) — 한글 두벌식(`한국어 두벌식`) 또는 영문(`ABC`).
 * macOS 는 한 번에 한 입력 소스만 활성되므로, 글자 종류가 바뀌면 Ctrl+Space 로 입력 소스를 전환해야 한다.
 */
enum class InputSourceKind(val label: String, val storageValue: String) {
    HANGUL("한글", "hangul"),
    ASCII("영문", "ascii")
}

/**
 * 입력 소스 자동 전환(v0.2.7) 설정·상태 저장소.
 * 운영 구현은 [AppPrefs](SharedPreferences 에 저장해 앱 재시작에도 유지), 테스트는 가짜 구현을 쓴다.
 */
interface InputSourceStore {
    /** 공용 설정 `auto_input_switch`. 기본 켜짐(true). */
    fun isAutoInputSwitchEnabled(): Boolean

    /**
     * 마지막으로 타이핑한 구간 종류 = 지금 맥북 입력 소스라고 **가정**하는 값.
     * 앱이 macOS 입력 소스를 직접 읽을 수 없어 이 가정을 쓴다. 저장값이 없으면 null(추정 불가).
     */
    fun lastInputSource(): InputSourceKind?

    /** 입력 소스 추정값 저장(null 이면 지움). */
    fun saveLastInputSource(kind: InputSourceKind?)
}

/**
 * 같은 입력 소스로 연속 입력할 문자열 구간 하나.
 * [kind] 가 null 이면 공백·줄바꿈·매핑 없는 문자(이모지 등)처럼 입력 소스와 무관한 문자만 있는 구간이다.
 */
data class InputRun(val kind: InputSourceKind?, val text: String)

/** 구간 하나와, 그 구간을 입력하기 전에 Ctrl+Space(이전 입력 소스로 전환)를 보낼지 여부. */
data class InputSourceStep(val run: InputRun, val switchBefore: Boolean)

/**
 * 한 메시지의 전체 입력 계획.
 * @property steps 순서대로 입력할 구간들
 * @property switchCount 이 메시지에서 보낼 Ctrl+Space 전환 키 수
 * @property resultingSource 모든 구간을 **끝까지 성공적으로** 입력했을 때 저장할 입력 소스 추정값.
 *   null 이면 상태를 바꾸지 않는다(자동 전환 꺼짐).
 */
data class InputSourcePlan(
    val steps: List<InputSourceStep>,
    val switchCount: Int,
    val resultingSource: InputSourceKind?
)

/**
 * 전송할 텍스트를 입력 소스가 바뀌는 지점(run) 기준으로 나누고, 구간별 Ctrl+Space 전환 여부를 계산하는 순수 로직.
 *
 * 문자 분류와 근거:
 * - **한글** — 한글 음절(U+AC00~U+D7A3)과 호환 자모(U+3131~U+3163, ㄱ~ㅣ: 두벌식이 쓰는 현대 자모) → [InputSourceKind.HANGUL].
 * - **ASCII** — 공백을 뺀 출력 가능한 ASCII(U+0021~U+007E): 영문·숫자·기호 → [InputSourceKind.ASCII].
 *   숫자·기호는 `HidKeyMap` 이 US 배열 키 위치로 보내므로 영문(ABC) 입력 소스와 짝을 이룬다(요구사항 예시: 숫자는 ASCII로).
 * - **입력 소스 무관(중립)** — 공백(U+0020)·탭(`\t`)·줄바꿈(`\r`,`\n`)·그 밖의 매핑 없는 문자(이모지 등).
 *   공백은 어느 입력 소스에서도 같은 가상 키( Space )이고, Enter/Tab 도 입력 소스와 무관하므로
 *   **앞 구간에 붙인다**(예: `한글 abc` → `[한글 ]` + `[abc]`). 공백 때문에 쓸데없이 입력 소스가 오갈지 않는다.
 *   텍스트 맨 앞의 중립 문자는 **뒤의 첫 구간**에 붙이고(예: ` 한글` → `[ 한글]`), 중립 문자만 있는 텍스트는
 *   `kind = null` 구간 하나가 되어 전환하지도, 상태를 바꾸지도 않는다.
 *
 * 상태 추적 규칙:
 * - 앱은 macOS 입력 소스를 직접 읽을 수 없으므로 `마지막으로 타이핑한 구간 종류 = 현재 입력 소스` 로 가정한다.
 * - 다음 구간(또는 다음 메시지의 첫 구간)의 종류가 가정과 다르면 그 구간 **앞에서** Ctrl+Space 를 한 번 보낸다.
 * - 추정 불가(저장값 null, 첫 메시지)면 첫 구간 앞에서는 전환 키를 보내지 않는다(맥북이 지금 어느 소스인지
 *   모르는 채로 보내면 오히려 반대로 바뀌므로). 첫 구간을 입력한 뒤부터 종류를 상태로 기록한다.
 */
object InputSourceSegmenter {

    /** macOS 기본 단축키 — Select the previous input source (이전 입력 소스로 전환). */
    const val SWITCH_SHORTCUT = "CTRL+SPACE"

    /** Ctrl+Space 의 HID 키 입력. [HidKeyMap.parseShortcut] 을 재사용한다. */
    val SWITCH_STROKE: KeyStroke = HidKeyMap.parseShortcut(SWITCH_SHORTCUT)
        ?: KeyStroke(HidModifier.CTRL, HidKeyMap.KEY_SPACE)

    /** 전환 키를 보낸 뒤 IME 가 입력 소스 전환을 인식할 시간(ms). 150~250ms 범위. */
    const val SWITCH_DELAY_MS = 200L

    /** 한 문자를 입력 소스 종류로 분류한다. null 이면 입력 소스와 무관한 중립 문자. */
    fun kindOf(c: Char): InputSourceKind? = when (c.code) {
        in 0xAC00..0xD7A3 -> InputSourceKind.HANGUL // 한글 음절
        in 0x3131..0x3163 -> InputSourceKind.HANGUL // 호환 자모 ㄱ~ㅣ
        in 0x21..0x7E -> InputSourceKind.ASCII       // 영문·숫자·기호 (공백 U+0020 제외)
        else -> null                                 // 공백·탭·줄바꿈·이모지 등
    }

    /** 텍스트를 연속 구간(run)으로 나눈다. 빈 문자열이면 빈 목록. */
    fun segment(text: String): List<InputRun> {
        if (text.isEmpty()) return emptyList()
        val kinds = ArrayList<InputSourceKind?>()
        val texts = ArrayList<StringBuilder>()
        val pendingNeutral = StringBuilder()

        for (c in text) {
            val kind = kindOf(c)
            if (kind == null) {
                pendingNeutral.append(c)
                continue
            }
            if (texts.isEmpty()) {
                // 맨 앞의 중립 문자는 뒤의 첫 구간에 붙인다.
                kinds.add(kind)
                texts.add(StringBuilder().append(pendingNeutral).append(c))
                pendingNeutral.setLength(0)
            } else if (kinds.last() == kind) {
                // 같은 종류가 이어지면 중립 문자(공백 등)째로 같은 구간에 이어 붙인다.
                texts.last().append(pendingNeutral).append(c)
                pendingNeutral.setLength(0)
            } else {
                // 종류가 바뀌는 지점 — 중립 문자(공백 등)는 앞 구간에 붙인다.
                texts.last().append(pendingNeutral)
                pendingNeutral.setLength(0)
                kinds.add(kind)
                texts.add(StringBuilder().append(c))
            }
        }
        if (pendingNeutral.isNotEmpty()) {
            if (texts.isEmpty()) {
                // 중립 문자만 있는 텍스트: 입력 소스 무관 구간 하나.
                kinds.add(null)
                texts.add(StringBuilder(pendingNeutral))
            } else {
                texts.last().append(pendingNeutral)
            }
        }
        return kinds.indices.map { InputRun(kinds[it], texts[it].toString()) }
    }

    /**
     * 텍스트 한 건의 입력 계획을 만든다.
     *
     * @param currentSource 현재 맥북 입력 소스라고 가정하는 값(마지막으로 타이핑한 구간 종류). null 이면 추정 불가.
     * @param autoSwitch `auto_input_switch` 설정. false 면 전환 키를 하나도 보내지 않고 상태도 바꾸지 않는다.
     */
    fun plan(
        text: String,
        currentSource: InputSourceKind?,
        autoSwitch: Boolean
    ): InputSourcePlan {
        val runs = segment(text)
        if (!autoSwitch) {
            // 자동 전환 꺼짐: 지금 입력 소스 그대로 모든 구간을 순서대로 입력만 한다.
            return InputSourcePlan(
                steps = runs.map { InputSourceStep(it, switchBefore = false) },
                switchCount = 0,
                resultingSource = null
            )
        }
        var assumed: InputSourceKind? = currentSource
        var switchCount = 0
        val steps = ArrayList<InputSourceStep>(runs.size)
        var lastTypedKind: InputSourceKind? = null
        for (run in runs) {
            val kind = run.kind
            if (kind == null) {
                // 입력 소스 무관 구간(공백 등): 전환하지 않고 가정도 그대로 둔다.
                steps.add(InputSourceStep(run, switchBefore = false))
                continue
            }
            val needSwitch = assumed != null && assumed != kind
            if (needSwitch) switchCount++
            steps.add(InputSourceStep(run, switchBefore = needSwitch))
            assumed = kind
            lastTypedKind = kind
        }
        return InputSourcePlan(
            steps = steps,
            switchCount = switchCount,
            // 입력 소스 무관 문자만 있으면 상태를 바꾸지 않는다(현재 값 유지).
            resultingSource = lastTypedKind ?: currentSource
        )
    }
}
