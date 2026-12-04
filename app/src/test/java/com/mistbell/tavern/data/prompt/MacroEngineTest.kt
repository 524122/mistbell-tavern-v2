package com.mistbell.tavern.data.prompt

import com.mistbell.tavern.data.interop.CharacterCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 宏引擎的回归：每个认得的宏、大小写与空白、未知宏保留、不递归、转义、trim。
 */
class MacroEngineTest {
    @Test
    fun replacesIdentityMacros() {
        val result = render("{{char}} 与 {{user}} 在说话")

        assertEquals("林岚 与 旅人 在说话", result.text)
        assertEquals(listOf("char", "user"), result.replaced)
        assertTrue(result.unknown.isEmpty())
    }

    @Test
    fun macroNamesAreCaseInsensitiveAndWhitespaceTolerant() {
        val result = render("{{CHAR}}|{{ char }}|{{Char}}")

        assertEquals("林岚|林岚|林岚", result.text)
        assertEquals(listOf("char"), result.replaced)
    }

    @Test
    fun replacesCardFieldMacros() {
        val text =
            "{{description}}|{{personality}}|{{scenario}}|{{mesExamples}}|" +
                "{{mesExamplesRaw}}|{{charVersion}}|{{charPrompt}}|{{charJailbreak}}"

        val result = render(text)

        // description 的取值里带着 {{char}}：单次 pass 不再展开它。
        assertEquals("{{char}} 的设定|性格|场景|示例|示例|1.2|系统|后置", result.text)
        assertEquals(8, result.replaced.size)
    }

    @Test
    fun newlineAndNoopInsertText() {
        assertEquals("第一行\n第二行", render("第一行{{newline}}第二行").text)
        assertEquals("前后", render("前{{noop}}后").text)
    }

    @Test
    fun trimRemovesSurroundingNewlinesOnly() {
        assertEquals("AB", render("A\n\n{{trim}}\n\nB").text)
        assertEquals("A  B", render("A \n{{trim}}\n B").text)
        assertEquals("AB", render("A{{trim}}\n\nB").text)
    }

    @Test
    fun keepsUnknownMacrosAndRecordsThem() {
        val result = render("{{time}} 与 {{getvar::x}}")

        assertEquals("{{time}} 与 {{getvar::x}}", result.text)
        assertEquals(listOf("time", "getvar::x"), result.unknown)
        assertTrue(result.replaced.isEmpty())
    }

    @Test
    fun keepsUnsupportedPipeMacroVerbatim() {
        val result = render("a{{pipe}}b")

        assertEquals("a{{pipe}}b", result.text)
        assertEquals(listOf("pipe"), result.unknown)
    }

    @Test
    fun flagsAndArgumentsMakeAMacroUnknown() {
        val result = render("{{#char}}|{{/char}}|{{!char}}|{{char::x}}")

        assertEquals("{{#char}}|{{/char}}|{{!char}}|{{char::x}}", result.text)
        assertEquals(listOf("#char", "/char", "!char", "char::x"), result.unknown)
    }

    @Test
    fun doesNotRecurseIntoReplacementValues() {
        val result = render("{{description}}")

        assertEquals("{{char}} 的设定", result.text)
        assertEquals(listOf("description"), result.replaced)
        assertTrue(result.unknown.isEmpty())
    }

    @Test
    fun doesNotResolveNestedMacrosInsideAnUnknownOne() {
        val result = render("{{getvar::{{char}}_mood}}")

        assertEquals("{{getvar::{{char}}_mood}}", result.text)
        assertEquals(listOf("getvar::{{char}}_mood"), result.unknown)
    }

    @Test
    fun escapedMacroStaysLiteral() {
        val result = render("字面量 \\{{char}} 结束")

        assertEquals("字面量 {{char}} 结束", result.text)
        assertTrue(result.replaced.isEmpty())
        assertTrue(result.unknown.isEmpty())
    }

    @Test
    fun unterminatedBracesStayLiteral() {
        val result = render("{{char 没有右括号")

        assertEquals("{{char 没有右括号", result.text)
        assertTrue(result.replaced.isEmpty())
        assertTrue(result.unknown.isEmpty())
    }

    @Test
    fun dedupesReplacedAndUnknownNames() {
        val result = render("{{char}}{{char}}{{time}}{{time}}")

        assertEquals("林岚林岚{{time}}{{time}}", result.text)
        assertEquals(listOf("char"), result.replaced)
        assertEquals(listOf("time"), result.unknown)
    }

    @Test
    fun emptyTextStaysEmpty() {
        val result = render("")

        assertEquals("", result.text)
        assertTrue(result.replaced.isEmpty())
        assertTrue(result.unknown.isEmpty())
    }

    @Test
    fun contextComesFromCardAndUserName() {
        val card =
            CharacterCard(
                name = "林岚",
                description = "设定",
                personality = "性格",
                scenario = "场景",
                exampleMessage = "示例",
                systemPrompt = "系统",
                postHistoryInstructions = "后置",
                characterVersion = "1.2",
            )

        val context = MacroContext.of(card, "旅人")

        assertEquals("林岚", context.charName)
        assertEquals("旅人", context.userName)
        assertEquals("设定", context.description)
        assertEquals("后置", context.postHistoryInstructions)
        assertEquals("1.2", context.characterVersion)
    }

    private fun render(text: String): MacroResult {
        val context =
            MacroContext(
                charName = "林岚",
                userName = "旅人",
                description = "{{char}} 的设定",
                personality = "性格",
                scenario = "场景",
                exampleMessage = "示例",
                systemPrompt = "系统",
                postHistoryInstructions = "后置",
                characterVersion = "1.2",
            )
        return MacroEngine.render(text, context)
    }
}
