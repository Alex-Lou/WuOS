package app.wuos.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class TextMenuTest {
    @Test fun aCapitalAtTheStartOnly() {
        assertEquals("Bonjour à tous", capitalStart("bONJOUR À TOUS"))
        assertEquals("École", capitalStart("ÉCOLE"))
        assertEquals("", capitalStart(""))
    }
}
