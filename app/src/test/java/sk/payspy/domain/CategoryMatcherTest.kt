package sk.payspy.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CategoryMatcherTest {
    @Test fun `longest pattern wins`() {
        val rules = listOf(Rule(1, "tes", 10), Rule(2, "tesco express", 20), Rule(3, "tesco", 30))
        assertEquals(20L, CategoryMatcher.match("tesco express bratislava", rules))
        assertEquals(30L, CategoryMatcher.match("tesco bratislava", rules))
    }

    @Test fun `tie on length goes to the lowest id`() {
        val rules = listOf(Rule(7, "abc", 70), Rule(3, "xyz", 30), Rule(5, "abc", 50))
        assertEquals(30L, CategoryMatcher.match("abc xyz", rules))
        assertEquals(50L, CategoryMatcher.match("abc", rules))
    }

    @Test fun `no match gives null`() {
        assertNull(CategoryMatcher.match("billa", listOf(Rule(1, "tesco", 10))))
        assertNull(CategoryMatcher.match("billa", emptyList()))
    }

    @Test fun `empty pattern never matches`() {
        assertNull(CategoryMatcher.match("billa", listOf(Rule(1, "", 10))))
    }

    @Test fun `pattern is contained anywhere in the key`() {
        assertEquals(1L, CategoryMatcher.match("pri billa 123", listOf(Rule(1, "billa", 1))))
    }
}
