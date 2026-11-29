package io.github.manig235.gloss.dict

/**
 * 단어장에 자동으로 넣지 않는 기능어(관사·대명사·전치사·접속사·조동사 등).
 * 눌러도 뜻은 보여 주지만 저장하지 않는다. 숙어의 일부일 때는 상관없다.
 */
object Stopwords {
    private val words = """
        a an the this that these those some any each every no all both either neither
        i me my mine myself you your yours yourself yourselves he him his himself she her hers herself
        it its itself we us our ours ourselves they them their theirs themselves
        who whom whose which what where when why how
        and or but nor so yet for if then than because while although though unless until whether
        of in on at by to from with without about above below over under into onto upon out up down off
        through across along around among between before after during against toward towards since via per
        be am is are was were been being have has had having do does did done doing
        will would shall should can could may might must ought
        not very just also too only as there here
        """.trim().split(Regex("\\s+")).toHashSet()

    fun contains(word: String): Boolean = word.trim().lowercase().replace('’', '\'') in words
}
