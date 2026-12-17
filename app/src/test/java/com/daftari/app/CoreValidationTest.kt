package com.daftari.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoreValidationTest {

    @Test
    fun parsesArabicDigitsAndDecimalSeparator() {
        assertEquals(1250L, parseAmount("١٢٫٥"))
    }

    @Test
    fun roundsAmountsToMinorCurrencyUnit() {
        assertEquals(124L, parseAmount("1.235"))
    }

    @Test
    fun rejectsZeroNegativeAndMalformedAmounts() {
        assertNull(parseAmount("0"))
        assertNull(parseAmount("-2"))
        assertNull(parseAmount("not-a-number"))
    }

    @Test
    fun normalizesArabicSecurityAnswers() {
        assertEquals(
            SecurityStore.normalizeAnswer("أحمد"),
            SecurityStore.normalizeAnswer("احمد")
        )
        assertEquals(
            SecurityStore.normalizeAnswer("مدرسة ١"),
            SecurityStore.normalizeAnswer("مدرسه 1")
        )
    }
}
