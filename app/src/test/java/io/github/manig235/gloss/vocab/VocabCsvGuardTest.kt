package io.github.manig235.gloss.vocab

import org.junit.Assert.assertEquals
import org.junit.Test

class VocabCsvGuardTest {
    @Test fun formulaLikeFieldsArePrefixed() {
        assertEquals("'=HYPERLINK(\"x\")", VocabCsv.guardFormula("=HYPERLINK(\"x\")"))
        assertEquals("'+1", VocabCsv.guardFormula("+1"))
        assertEquals("'@cmd", VocabCsv.guardFormula("@cmd"))
        assertEquals("plain", VocabCsv.guardFormula("plain"))
        assertEquals("", VocabCsv.guardFormula(""))
    }
}
