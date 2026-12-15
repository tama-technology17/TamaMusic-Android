package com.tamamusic.data.lyrics

/**
 * On-device romanization for scripts the lyric providers leave untranslated:
 * Hangul syllables (Revised Romanization of Korean) and Japanese kana
 * (Hepburn). Kanji/hanzi are deliberately left untouched because their
 * reading is ambiguous without a dictionary; mixed text has only its
 * Hangul/kana runs transliterated.
 *
 * This is a table-driven approximation of the official RR rules (initial
 * name-based rendering plus the common liaison/nasalization adjustments),
 * not a pronunciation dictionary. Results are computed once at mapping time
 * and cached inside the lyrics document, so rendering never pays for this.
 */
object Romanizer {

    /** True when [text] contains anything this romanizer can convert. */
    fun needsRomanization(text: String): Boolean =
        text.any {
            it in '\uAC00'..'\uD7A3' || it in '\u3130'..'\u318F' || isKana(it) ||
                (it.code in 0x1100..0x11FF) // Hangul Jamo block
        }

    /**
     * Romanizes the Hangul/kana runs of [text], leaving every other
     * character (Latin, punctuation, kanji — and the spaces between them)
     * untouched. Returns null when the text has at least one convertible
     * character but nothing convertible was produced, so callers can tell
     * "not applicable" apart from "empty".
     */
    fun romanize(text: String): String? {
        if (!needsRomanization(text)) return null
        val out = StringBuilder(text.length * 2)
        var convertedAny = false
        var index = 0
        while (index < text.length) {
            val ch = text[index]
            when {
                ch.code in 0x1100..0x11FF -> {
                    // Decomposed jamo sequence: recompose into syllables.
                    var end = index
                    while (end < text.length && text[end].code in 0x1100..0x11FF) end++
                    val composed = composeJamo(text.substring(index, end))
                    composed?.let { out.append(it); convertedAny = true }
                        ?: out.append(text, index, end)
                    index = end
                }

                ch in '\uAC00'..'\uD7A3' -> {
                    // One space-separated Korean word at a time so the
                    // liaison rules apply within the word, like RR does.
                    var end = index
                    while (end < text.length && text[end] in '\uAC00'..'\uD7A3') end++
                    out.append(romanizeHangulWord(text.substring(index, end)))
                    convertedAny = true
                    index = end
                }

                ch in '\u3130'..'\u318F' -> {
                    // Compatibility jamo: map the common initials directly.
                    val mapped = COMPAT_JAMO[ch]
                    if (mapped != null) {
                        out.append(mapped)
                        convertedAny = true
                    } else {
                        out.append(ch)
                    }
                    index++
                }

                isKana(ch) -> {
                    val (romaji, consumed) = kanaAt(text, index)
                    out.append(romaji)
                    if (romaji.isNotEmpty()) convertedAny = true
                    index += consumed.coerceAtLeast(1)
                }

                else -> {
                    out.append(ch)
                    index++
                }
            }
        }
        return if (convertedAny) out.toString() else null
    }

    private fun isKana(ch: Char): Boolean =
        ch in '\u3040'..'\u309F' || ch in '\u30A0'..'\u30FF'

    // -- Hangul (Revised Romanization) ------------------------------------

    private val CHOSEONG = arrayOf(
        "g", "kk", "n", "d", "tt", "r", "m", "b", "pp", "s", "ss", "", "j", "jj", "c", "k", "t", "p", "h",
    )
    private val JUNGSEONG = arrayOf(
        "a", "ae", "ya", "yae", "eo", "e", "yeo", "ye", "o", "wa", "wae", "oe", "yo", "u", "wo", "we", "wi", "yu", "eu", "ui", "i",
    )
    /** Jongseong rendering after a syllable, before any liaison.
     *  Index: 0 none, 1 ㄱ, 2 ㄲ, 3 ㄳ, 4 ㄴ, 5 ㄵ, 6 ㄶ, 7 ㄷ, 8 ㄹ, 9 ㄺ,
     *  10 ㄻ, 11 ㄼ, 12 ㄽ, 13 ㄾ, 14 ㄿ, 15 ㅀ, 16 ㅁ, 17 ㅂ, 18 ㅄ, 19 ㅅ,
     *  20 ㅆ, 21 ㅇ, 22 ㅈ, 23 ㅊ, 24 ㅋ, 25 ㅌ, 26 ㅍ, 27 ㅎ */
    private val JONGSEONG = arrayOf(
        "", "k", "k", "k", "n", "n", "n", "t", "l", "k", "m", "p", "l", "l", "l", "l", "m", "p", "p", "t", "t", "ng", "t", "t", "k", "t", "p", "t",
    )

    /** Leading sound a final consonant takes when it liaises into an
     *  onsetless next syllable. Index matches [JONGSEONG]. */
    private val JONGSEONG_LIAISON = arrayOf(
        "", "g", "kk", "k", "n", "n", "n", "d", "r", "k", "m", "b", "l", "l", "l", "l", "m", "b", "b", "s", "ss", "ng", "j", "c", "k", "t", "p", "h",
    )

    private fun romanizeHangulWord(word: String): String =
        romanizeSyllables(word.map { syllableParts(it) })

    private fun romanizeSyllables(syllables: List<Triple<Int, Int, Int>>): String {
        val out = StringBuilder()
        for (i in syllables.indices) {
            val (cho, jung, jong) = syllables[i]
            val next = syllables.getOrNull(i + 1)
            // Liaison: when the next syllable has no onset (chosung ㅇ), a
            // final consonant moves over and takes its leading sound.
            val liaisonSound = if (next != null && next.first == 11 && jong != 0) {
                JONGSEONG_LIAISON[jong]
            } else {
                ""
            }
            out.append(CHOSEONG[cho]).append(JUNGSEONG[jung]).append(liaisonSound)
            if (jong != 0 && liaisonSound.isEmpty()) {
                // Nasalization: a final stop before a nasal onset renders
                // as 'n' (학력 -> hangnyeok style).
                val nasalized = next != null && jong in intArrayOf(1, 16) &&
                    next.first in intArrayOf(2, 6)
                out.append(if (nasalized) "n" else JONGSEONG[jong])
            }
        }
        return out.toString()
    }

    private fun composeJamo(jamo: String): String? {
        if (jamo.isEmpty()) return null
        val syllables = mutableListOf<Triple<Int, Int, Int>>()
        var i = 0
        while (i < jamo.length) {
            val choJamo = jamo[i].code - 0x1100
            if (choJamo !in 0..18) return null
            val jungJamo = jamo.getOrNull(i + 1)?.code?.minus(0x1161) ?: return null
            if (jungJamo !in 0..20) return null
            var jong = 0
            var consumed = 2
            val jongJamo = jamo.getOrNull(i + 2)?.code?.minus(0x11A8) ?: -1
            // Jongseong jamo run U+11A8..U+11C2 (indices 0..26 -> jong 1..27);
            // U+11C3 is unassigned and must not become jong=28 (array bounds).
            if (jongJamo in 0..26) {
                jong = jongJamo + 1
                consumed = 3
            }
            syllables += Triple(choJamo, jungJamo, jong)
            i += consumed
        }
        return if (syllables.isEmpty()) null else romanizeSyllables(syllables)
    }

    private fun syllableParts(ch: Char): Triple<Int, Int, Int> {
        val code = ch.code - 0xAC00
        val cho = code / 588
        val jung = (code % 588) / 28
        val jong = code % 28
        return Triple(cho, jung, jong)
    }

    // -- Japanese kana (Hepburn) ------------------------------------------

    private val KANA = mapOf(
        'あ' to "a", 'い' to "i", 'う' to "u", 'え' to "e", 'お' to "o",
        'か' to "ka", 'き' to "ki", 'く' to "ku", 'け' to "ke", 'こ' to "ko",
        'さ' to "sa", 'し' to "shi", 'す' to "su", 'せ' to "se", 'そ' to "so",
        'た' to "ta", 'ち' to "chi", 'つ' to "tsu", 'て' to "te", 'と' to "to",
        'な' to "na", 'に' to "ni", 'ぬ' to "nu", 'ね' to "ne", 'の' to "no",
        'は' to "ha", 'ひ' to "hi", 'ふ' to "fu", 'へ' to "he", 'ほ' to "ho",
        'ま' to "ma", 'み' to "mi", 'む' to "mu", 'め' to "me", 'も' to "mo",
        'や' to "ya", 'ゆ' to "yu", 'よ' to "yo",
        'ら' to "ra", 'り' to "ri", 'る' to "ru", 'れ' to "re", 'ろ' to "ro",
        'わ' to "wa", 'を' to "wo", 'ん' to "n",
        'が' to "ga", 'ぎ' to "gi", 'ぐ' to "gu", 'げ' to "ge", 'ご' to "go",
        'ざ' to "za", 'じ' to "ji", 'ず' to "zu", 'ぜ' to "ze", 'ぞ' to "zo",
        'だ' to "da", 'ぢ' to "ji", 'づ' to "zu", 'で' to "de", 'ど' to "do",
        'ば' to "ba", 'び' to "bi", 'ぶ' to "bu", 'べ' to "be", 'ぼ' to "bo",
        'ぱ' to "pa", 'ぴ' to "pi", 'ぷ' to "pu", 'ぺ' to "pe", 'ぽ' to "po",
        'ゃ' to "ya", 'ゅ' to "yu", 'ょ' to "yo",
        'ぁ' to "a", 'ぃ' to "i", 'ぅ' to "u", 'ぇ' to "e", 'ぉ' to "o",
    )

    private fun toKatakana(ch: Char): Char =
        if (ch in '\u3041'..'\u3096') (ch.code + 0x60).toChar() else ch

    private fun kanaBase(ch: Char): String? {
        val kata = toKatakana(ch)
        KANA[ch]?.let { return it }
        return KANA[kata] ?: KANA[(kata.code - 0x60).toChar()]
    }

    /** Returns the romaji for the kana at [index] and how many chars it consumed. */
    private fun kanaAt(text: String, index: Int): Pair<String, Int> {
        val ch = text[index]
        if (ch == 'ー') return "" to 1 // long-vowel mark: previous vowel already implies length
        if (ch == 'っ' || ch == 'ッ') {
            // Geminate: double the next consonant (がっこう -> gakkou).
            val next = text.getOrNull(index + 1) ?: return "" to 1
            val nextRomaji = kanaBase(next) ?: return "" to 1
            val doubled = if (nextRomaji.startsWith("ch")) "c" else nextRomaji.first().toString()
            return doubled to 1
        }
        val base = kanaBase(ch) ?: return ch.toString() to 1
        // Yoon digraphs: きゃ -> kya, しゃ -> sha, ちゃ -> cha.
        val next = text.getOrNull(index + 1)
        if (next != null && next in SMALL_YOON) {
            val small = kanaBase(next).orEmpty()
            val merged = when {
                base.endsWith("ch") -> base + small.removePrefix("y")
                base.endsWith("sh") -> base + small.removePrefix("y")
                base.endsWith("j") -> base + small.removePrefix("y")
                else -> base.dropLast(1) + small
            }
            return merged to 2
        }
        return base to 1
    }

    private val SMALL_YOON = setOf('ゃ', 'ゅ', 'ょ', 'ャ', 'ュ', 'ョ')

    private val COMPAT_JAMO = mapOf(
        'ㄱ' to "g", 'ㄲ' to "kk", 'ㄴ' to "n", 'ㄷ' to "d", 'ㄸ' to "tt",
        'ㄹ' to "r", 'ㅁ' to "m", 'ㅂ' to "b", 'ㅃ' to "pp", 'ㅅ' to "s",
        'ㅆ' to "ss", 'ㅇ' to "", 'ㅈ' to "j", 'ㅉ' to "jj", 'ㅊ' to "c",
        'ㅋ' to "k", 'ㅌ' to "t", 'ㅍ' to "p", 'ㅎ' to "h",
    )
}
