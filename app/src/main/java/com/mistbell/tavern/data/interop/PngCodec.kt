package com.mistbell.tavern.data.interop

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Deflater

/**
 * 最小 PNG 编解码：只认签名、IHDR、tEXt、IDAT、IEND。
 *
 * 角色卡只需要在 PNG 里塞两段 tEXt 文本，所以按 PNG 规范自己实现，
 * 不引额外依赖（licenseGuard 只扫得到 Gradle 依赖，参考纪律也要求格式自己写）。
 *
 * tEXt 正文按酒馆角色卡的约定存 base64：酒馆的 character-card-parser 读写 `chara` / `ccv3`
 * 时都是 `Buffer.from(text, 'base64')`，写明文 JSON 进去它解出来是垃圾，卡会导不进去。
 * 读的时候先按 base64 解，解不出来再按明文用——修这个之前本仓库写出的卡是明文，
 * 那些卡已经在用户手里，不能因为改了编码就导不回来。
 *
 * 立绘不在这里画：[rewriteTextChunks] 在导入时留下的原图上只换卡数据文本块，
 * 图像与其余块原样带回去；没有原图（JSON 卡、手工新建的角色）才用 [write] 画占位图。
 */
object PngCodec {
    private const val BYTES_PER_PIXEL = 3
    private const val BIT_DEPTH = 8
    private const val COLOR_TYPE_TRUE_COLOR = 2
    private const val COMPRESSION_NONE = 0
    private const val FILTER_NONE = 0
    private const val INTERLACE_NONE = 0
    private const val FILTER_BYTE = 0
    private const val IMAGE_SIZE = 64
    private const val BASE_TONE = 120
    private const val TONE_MASK = 0x3F
    private const val BUFFER_SIZE = 8192

    /**
     * 写一张 PNG：灰度占位图 + 若干 tEXt 文本。
     *
     * 块序遵循酒馆的 character-card-parser 策略：`chara` 在前、`ccv3` 在后。
     */
    fun write(
        textChunks: List<Pair<String, String>>,
        seed: Int,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(PngChunks.signature)
        PngChunks.writeChunk(out, PngChunks.IHDR, header(IMAGE_SIZE, IMAGE_SIZE))
        textChunks.forEach { (keyword, text) ->
            PngChunks.writeChunk(out, PngChunks.TEXT, PngChunks.textChunk(keyword, text))
        }
        PngChunks.writeChunk(out, PngChunks.IDAT, compressedImage(seed))
        PngChunks.writeChunk(out, PngChunks.IEND, ByteArray(0))
        return out.toByteArray()
    }

    /**
     * 读 PNG 里的 tEXt 文本。返回按块序排列的 Map（LinkedHashMap 保持插入序）。
     *
     * 不是 PNG 就返回空 Map——导入器据此判定"这不是卡"。
     */
    fun readTextChunks(bytes: ByteArray): Map<String, String> {
        if (!PngChunks.hasSignature(bytes)) return emptyMap()
        val result = LinkedHashMap<String, String>()
        var offset = PngChunks.signature.size
        var finished = false
        while (!finished && offset + PngChunks.HEADER_BYTES <= bytes.size) {
            val chunk = readChunk(bytes, offset)
            if (chunk == null) {
                finished = true
            } else {
                chunk.text?.let { text -> result[text.first] = text.second }
                finished = chunk.type == PngChunks.IEND
                offset = chunk.nextOffset
            }
        }
        return result
    }

    /** 是不是 PNG：只看签名。导入时用它决定要不要把原图留下来。 */
    fun isPng(bytes: ByteArray): Boolean = PngChunks.hasSignature(bytes)

    /**
     * 在原图上换掉卡数据文本块，立绘与其余块原样保留。
     * 原图认不出来、块放不下、没有图像数据或没有自己的 IEND，就返回 null。
     *
     * 调用方（StCardCodec）拿到 null 就退回 [write] 的占位图，不写坏文件。
     */
    fun rewriteTextChunks(
        original: ByteArray,
        textChunks: List<Pair<String, String>>,
        replacedKeywords: Set<String>,
    ): ByteArray? = PngTextRewriter.rewrite(original, textChunks, replacedKeywords)

    private fun readChunk(
        bytes: ByteArray,
        offset: Int,
    ): Chunk? {
        val end = PngChunks.chunkEnd(bytes, offset) ?: return null
        val dataStart = offset + PngChunks.HEADER_BYTES
        val length = end - dataStart - PngChunks.INT_BYTES
        val type = String(bytes, offset + PngChunks.INT_BYTES, PngChunks.INT_BYTES, Charsets.ISO_8859_1)
        val text = if (type == PngChunks.TEXT) textOf(bytes, dataStart, length) else null
        return Chunk(type, text, end)
    }

    private fun textOf(
        bytes: ByteArray,
        dataStart: Int,
        length: Int,
    ): Pair<String, String>? {
        val data = bytes.copyOfRange(dataStart, dataStart + length)
        val separator = data.indexOf(0)
        if (separator <= 0) return null
        val keyword = String(data, 0, separator, Charsets.ISO_8859_1)
        return keyword to decodeChunkText(data, separator + 1)
    }

    /**
     * tEXt 正文：先按 base64 解（酒馆角色卡的约定），解不出来就按 UTF-8 明文用。
     *
     * base64 里的空白先滤掉：有的工具会把长串按行折起来，严格解码器不认换行。
     */
    private fun decodeChunkText(
        data: ByteArray,
        start: Int,
    ): String {
        val raw = data.copyOfRange(start, data.size)
        val base64 = String(raw, Charsets.ISO_8859_1).filterNot { it.isWhitespace() }
        val decoded = runCatching { Base64.getDecoder().decode(base64) }.getOrNull()
        return if (decoded != null) String(decoded, Charsets.UTF_8) else String(raw, Charsets.UTF_8)
    }

    private fun header(
        width: Int,
        height: Int,
    ): ByteArray {
        val data = ByteArrayOutputStream()
        PngChunks.writeInt(data, width)
        PngChunks.writeInt(data, height)
        data.write(BIT_DEPTH)
        data.write(COLOR_TYPE_TRUE_COLOR)
        data.write(COMPRESSION_NONE)
        data.write(FILTER_NONE)
        data.write(INTERLACE_NONE)
        return data.toByteArray()
    }

    private fun compressedImage(seed: Int): ByteArray {
        val tone = BASE_TONE + (seed and TONE_MASK)
        val row = ByteArray(1 + IMAGE_SIZE * BYTES_PER_PIXEL)
        row[0] = FILTER_BYTE.toByte()
        for (index in 0 until IMAGE_SIZE) {
            val offset = 1 + index * BYTES_PER_PIXEL
            row[offset] = tone.toByte()
            row[offset + 1] = tone.toByte()
            row[offset + 2] = tone.toByte()
        }
        val raw = ByteArray(row.size * IMAGE_SIZE)
        for (line in 0 until IMAGE_SIZE) {
            System.arraycopy(row, 0, raw, line * row.size, row.size)
        }
        val deflater = Deflater()
        deflater.setInput(raw)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER_SIZE)
        while (!deflater.finished()) {
            out.write(buffer, 0, deflater.deflate(buffer))
        }
        deflater.end()
        return out.toByteArray()
    }

    private data class Chunk(
        val type: String,
        val text: Pair<String, String>?,
        val nextOffset: Int,
    )
}
