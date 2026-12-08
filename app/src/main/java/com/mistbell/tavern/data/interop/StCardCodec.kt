package com.mistbell.tavern.data.interop

/**
 * SillyTavern 角色卡的读写。
 *
 * 读：PNG 优先取 `ccv3`，没有再用 `chara`（与酒馆的 character-card-parser 一致）；
 * 不是 PNG 时再按 JSON 卡解析（ST 生态里 .json 卡同样是常见形态）。
 *
 * 写：`chara`（v2）在前、`ccv3`（v3）在后，两个 chunk 都写。
 * 给了原卡 PNG（导入时留下的）就只换卡数据文本块，立绘原样带回去；否则写占位图。
 */
object StCardCodec {
    const val CHUNK_V2 = "chara"
    const val CHUNK_V3 = "ccv3"

    fun read(bytes: ByteArray): CharacterCard? {
        val texts = PngCodec.readTextChunks(bytes)
        val raw = texts[CHUNK_V3] ?: texts[CHUNK_V2]
        if (raw != null) return CardParser.parse(raw)
        return readJsonCard(bytes)
    }

    fun write(
        card: CharacterCard,
        image: ByteArray? = null,
    ): ByteArray {
        val chunks =
            listOf(
                CHUNK_V2 to CardJson.buildV2(card),
                CHUNK_V3 to CardJson.buildV3(card),
            )
        // 原图认不出来（不是 PNG、缺 IHDR、块长度越界）就退回占位图，不写坏文件。
        val rewritten = image?.let { PngCodec.rewriteTextChunks(it, chunks, setOf(CHUNK_V2, CHUNK_V3)) }
        return rewritten ?: PngCodec.write(chunks, card.name.hashCode())
    }

    private fun readJsonCard(bytes: ByteArray): CharacterCard? {
        val text = runCatching { String(bytes, Charsets.UTF_8) }.getOrNull()
        if (text == null || !text.trimStart().startsWith("{")) return null
        return CardParser.parse(text)
    }
}
