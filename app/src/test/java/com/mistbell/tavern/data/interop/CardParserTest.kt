package com.mistbell.tavern.data.interop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 角色卡解析的回归：三种卡形状都要认，未知字段要透传。
 */
class CardParserTest {
    @Test
    fun parsesCardWithFieldsAtRoot() {
        val card = CardParser.parse("""{"spec":"chara_card_v2","name":"阿岚","first_mes":"你好"}""")

        assertNotNull(card)
        assertEquals("阿岚", card?.name)
        assertEquals("你好", card?.firstMessage)
    }

    @Test
    fun parsesCardWrappedInData() {
        val card = CardParser.parse("""{"spec":"chara_card_v3","data":{"name":"阿岚","personality":"安静"}}""")

        assertNotNull(card)
        assertEquals("阿岚", card?.name)
        assertEquals("安静", card?.personality)
    }

    @Test
    fun parsesLegacyV1Keys() {
        val stream =
            requireNotNull(
                javaClass.classLoader?.getResourceAsStream("fixtures/character-card-v1.json"),
            )

        val card = CardParser.parse(stream.bufferedReader().use { it.readText() })

        assertNotNull(card)
        assertEquals("老卡", card?.name)
        assertEquals("暴躁", card?.personality)
        assertEquals("酒馆", card?.scenario)
        assertEquals("喝一杯？", card?.firstMessage)
    }

    @Test
    fun keepsUnknownFieldsForPassthrough() {
        val card = CardParser.parse("""{"name":"阿岚","nickname":"小岚","source":"手写"}""")

        assertNotNull(card)
        assertNotNull(card?.extras)
        assertTrue(card?.extras?.containsKey("nickname") == true)
        assertTrue(card?.extras?.containsKey("source") == true)
    }

    @Test
    fun readsFixtureFile() {
        val stream =
            requireNotNull(
                javaClass.classLoader?.getResourceAsStream("fixtures/character-card-v2.json"),
            )

        val card = CardParser.parse(stream.bufferedReader().use { it.readText() })

        assertNotNull(card)
        assertEquals("林岚", card?.name)
        assertEquals(listOf("fixture", "中文"), card?.tags)
        assertEquals(listOf("「今天关得早。」"), card?.alternateGreetings)
    }
}
