package com.nuvio.tv.ui.screens.sportslive

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SportsLiveLazyKeysTest {
    @Test
    fun `unique ids keep their own keys`() {
        assertEquals(listOf("a", "b", "c"), listOf("a", "b", "c").uniqueLazyKeys { it })
    }

    @Test
    fun `a repeated id gets a suffix and the first keeps its key`() {
        val keys = listOf("g1", "g2", "g1", "g1").uniqueLazyKeys { it }
        assertEquals(listOf("g1", "g2", "g1#2", "g1#3"), keys)
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test
    fun `a suffixed key cannot collide with a real id that looks like it`() {
        val keys = listOf("g1", "g1", "g1#2").uniqueLazyKeys { it }
        assertTrue(keys.size == keys.toSet().size, "keys were $keys")
    }

    @Test
    fun `empty list gives no keys`() {
        assertEquals(emptyList(), emptyList<String>().uniqueLazyKeys { it })
    }
}
