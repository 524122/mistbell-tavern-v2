package com.mistbell.tavern.data.memory

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 关掉和迁移留下的空值都不算打开。只有显式打开才注入、才抽取。 */
class MemorySwitchTest {
    @Test
    fun nullAndFalseStayOff() {
        assertFalse(MemorySwitch.on(null))
        assertFalse(MemorySwitch.on(false))
        assertTrue(MemorySwitch.on(true))
    }
}
