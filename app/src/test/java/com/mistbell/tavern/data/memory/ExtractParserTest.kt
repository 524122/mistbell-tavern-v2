package com.mistbell.tavern.data.memory

import org.junit.Assert.assertEquals
import org.junit.Test

/** 模型输出收成事实时，问句不能当成已经成立的事实。 */
class ExtractParserTest {
    @Test
    fun questionShapedFactsAreDropped() {
        val output =
            "{\"facts\":[" +
                "{\"subject\":\"林岚\",\"relation\":\"likes\",\"object\":\"春雨\"," +
                "\"type\":\"preference\",\"raw\":\"林岚现在还喜欢春雨吗？\",\"importance\":0.6}," +
                "{\"subject\":\"林岚\",\"relation\":\"likes\",\"object\":\"春雨\"," +
                "\"type\":\"preference\",\"raw\":\"林岚说她喜欢春雨。\",\"importance\":0.6}]}"

        val facts = ExtractParser.facts(output, sourceMessageId = 1L)

        assertEquals(1, facts.size)
        assertEquals("林岚说她喜欢春雨。", facts.single().rawText)
        assertEquals("preference", facts.single().type)
    }

    @Test
    fun noisyTypesCollapseIntoStableBuckets() {
        val output =
            "{\"facts\":[" +
                "{\"subject\":\"用户\",\"relation\":\"works_at\",\"object\":\"码头\"," +
                "\"type\":\"occupation\",\"raw\":\"我在码头做事。\",\"importance\":0.6}," +
                "{\"subject\":\"用户\",\"relation\":\"has\",\"object\":\"白猫\"," +
                "\"type\":\"pet\",\"raw\":\"我养了一只白猫。\",\"importance\":0.6}," +
                "{\"subject\":\"环境\",\"relation\":\"observed\",\"object\":\"檐角\"," +
                "\"type\":\"observation\",\"raw\":\"雨从檐角落下。\",\"importance\":0.6}]}"

        val types = ExtractParser.facts(output, sourceMessageId = 1L).map { it.type }

        assertEquals(listOf("work", "belonging", "other"), types)
    }
}
