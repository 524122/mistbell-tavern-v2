package com.mistbell.tavern.data.backup

import java.security.MessageDigest

/**
 * 摘要计算。
 *
 * 用 SHA-256 而不是 CRC：备份是用户手动搬运的文件，摘要只用来发现损坏，
 * 不做签名，碰撞概率不用管，但实现要短到能一眼看懂。
 *
 * 注意摘要算的是**内容**，不是内容本身的十六进制。
 * 早先写成十六进制编码时，摘要会跟数据一样长：一张几百 KB 的立绘，
 * 清单里就会多出几百 KB 的十六进制文本。
 */
internal object BackupDigests {
    private const val BYTE_MASK = 0xFF
    private const val NIBBLE_BITS = 4
    private const val NIBBLE_MASK = 0x0F
    private const val SHA_256 = "SHA-256"
    private val HEX = "0123456789abcdef".toCharArray()

    /** 内容的 SHA-256，小写十六进制，长度固定 64 个字符。 */
    fun hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance(SHA_256).digest(bytes)
        val out = CharArray(digest.size * 2)
        digest.forEachIndexed { index, byte ->
            val value = byte.toInt() and BYTE_MASK
            out[index * 2] = HEX[value ushr NIBBLE_BITS]
            out[index * 2 + 1] = HEX[value and NIBBLE_MASK]
        }
        return String(out)
    }
}
