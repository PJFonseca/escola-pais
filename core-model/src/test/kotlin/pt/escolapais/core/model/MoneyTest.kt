package pt.escolapais.core.model

import kotlin.test.Test
import kotlin.test.assertEquals

class MoneyTest {
    @Test fun parsesDecimalStrings() {
        assertEquals(146L, Money.ofEuros("1.46").cents)
        assertEquals(146L, Money.ofEuros("1,46").cents)
        assertEquals(123450L, Money.ofEuros("1 234,50 €").cents)
        assertEquals(146L, Money.ofEuros(1.46).cents)
    }

    @Test fun formatsInPortuguese() {
        assertEquals("1,46 €", Money(146).format())
        assertEquals("26,28 €", Money(2628).format())
        assertEquals("-3,05 €", Money(-305).format())
        assertEquals("0,00 €", Money.ZERO.format())
    }

    @Test fun arithmetic() {
        assertEquals(Money(300), Money(146) + Money(154))
        assertEquals(true, Money(10) < Money(11))
    }
}
