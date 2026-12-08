package com.mistbell.tavern.data.interop

import java.io.ByteArrayOutputStream

/**
 * 在一张已有的 PNG 上换掉指定的文本块：图像与其余块原样保留。
 *
 * 为什么需要它：导入时把原卡整张 PNG 留下来，导出时只换卡数据文本块，
 * 立绘（IHDR + IDAT）才不会被占位图顶掉——重新画一张 64×64 的灰图等于把用户的图丢了。
 */
internal object PngTextRewriter {
    /**
     * [replacedKeywords] 里的关键词（chara / ccv3）出现在 tEXt / iTXt / zTXt 上就整块丢掉，
     * 三种块的关键词都在数据最前面、到第一个 NUL 为止，所以按同一种方式认。
     *
     * 认不出 IHDR、块放不下、没看到带数据的 IDAT、或没走到原图自己的 IEND，都返回 null：
     * 调用方退回占位图。文件在块边界上提前结束时不能补一个 IEND 就当成功——
     * 卡文本常常写在 IDAT 前面，那样会导出一张有卡数据、没有图像的 PNG。
     */
    fun rewrite(
        original: ByteArray,
        textChunks: List<Pair<String, String>>,
        replacedKeywords: Set<String>,
    ): ByteArray? {
        val usable = PngChunks.hasSignature(original) && startsWithHeader(original)
        return if (usable) rebuild(original, textChunks, replacedKeywords) else null
    }

    private fun startsWithHeader(bytes: ByteArray): Boolean {
        val typeStart = PngChunks.signature.size + PngChunks.INT_BYTES
        val enough = bytes.size >= typeStart + PngChunks.INT_BYTES
        val type = if (enough) String(bytes, typeStart, PngChunks.INT_BYTES, Charsets.ISO_8859_1) else ""
        return type == PngChunks.IHDR
    }

    /** 逐块复制原图：IHDR 之后插上新文本块，要换的文本块整块丢掉，其余原样。 */
    private fun rebuild(
        original: ByteArray,
        textChunks: List<Pair<String, String>>,
        replacedKeywords: Set<String>,
    ): ByteArray? {
        val out = ByteArrayOutputStream()
        out.write(PngChunks.signature)
        var offset = PngChunks.signature.size
        var inserted = false
        var sawImage = false
        var sawEnd = false
        while (!sawEnd) {
            val end = PngChunks.chunkEnd(original, offset) ?: break
            val type = String(original, offset + PngChunks.INT_BYTES, PngChunks.INT_BYTES, Charsets.ISO_8859_1)
            val dataStart = offset + PngChunks.HEADER_BYTES
            val length = end - dataStart - PngChunks.INT_BYTES
            if (type == PngChunks.IEND) {
                sawEnd = true
            } else {
                // 只在文本块上认关键词：IDAT 有几百 KB，扫一遍不值。
                val replaced =
                    type in PngChunks.TEXT_TYPES &&
                        PngChunks.keywordAt(original, dataStart, length) in replacedKeywords
                if (!replaced) out.write(original, offset, end - offset)
                if (type == PngChunks.IHDR) {
                    writeTextChunks(out, textChunks)
                    inserted = true
                }
                if (type == PngChunks.IDAT && length > 0) sawImage = true
                offset = end
            }
        }
        if (!inserted || !sawImage || !sawEnd) return null
        PngChunks.writeChunk(out, PngChunks.IEND, ByteArray(0))
        return out.toByteArray()
    }

    private fun writeTextChunks(
        out: ByteArrayOutputStream,
        textChunks: List<Pair<String, String>>,
    ) {
        textChunks.forEach { (keyword, text) ->
            PngChunks.writeChunk(out, PngChunks.TEXT, PngChunks.textChunk(keyword, text))
        }
    }
}
