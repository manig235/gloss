package io.github.manig235.gloss.dict

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class DictionaryFormTest {
    @Before fun setUp() {
        Dictionary.setForTest(mapOf(
            "eroded" to listOf("erode" to "participle past"),
            "convened" to listOf("convene" to "participle past"),
            "taken" to listOf("take" to "participle past"),
            "mines" to listOf("mine" to "plural"),
            "ravages" to listOf("ravage" to "present singular third-person"),
            "fueling" to listOf("fuel" to "participle present"),
        ))
    }

    @Test fun pastVsParticipleFromContext() {
        assertEquals("과거형", Dictionary.formLabel("eroded", "erode", "The river "))
        assertEquals("과거분사", Dictionary.formLabel("eroded", "erode", "The river has "))
        assertEquals("과거분사", Dictionary.formLabel("hastily convened", "hastily convene", "online, was "))
    }

    @Test fun otherForms() {
        assertEquals("복수형", Dictionary.formLabel("mines", "mine"))
        assertEquals("3인칭 단수", Dictionary.formLabel("ravages", "ravage"))
        assertEquals("-ing형", Dictionary.formLabel("fueling", "fuel"))
        assertNull(Dictionary.formLabel("erode", "erode"))
    }

    @Test fun lemmaFromForms() {
        assertEquals("erode", Dictionary.lemmaOf("eroded"))
        assertEquals("hastily convene", Dictionary.lemmaOf("hastily convened"))
    }
}
