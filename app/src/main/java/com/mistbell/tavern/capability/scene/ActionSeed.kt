package com.mistbell.tavern.capability.scene

/**
 * 一次行动的随机种子。
 *
 * 只从持久化、跨重启稳定的 id 派生：会话 id、行动消息 id（即 settlementId）与行动 id。
 * 不读时钟、不读消息条数、不读界面状态；同一次结算重放多少次都掷出同一个数。
 * 回退后在另一条分支重新行动会生成新的行动消息 id，因此是新的一次掷骰。
 */
object ActionSeed {
    private const val OFFSET = -3750763034362895579L
    private const val PRIME = 1099511628211L
    private const val BITS = 64
    private const val SHIFT = 8
    private const val MASK = 0xFFL

    fun of(
        conversationId: Long,
        settlementId: Long,
        actionId: String,
    ): Long {
        var hash = OFFSET
        hash = step(hash, conversationId)
        hash = step(hash, settlementId)
        actionId.toByteArray(Charsets.UTF_8).forEach { byte ->
            hash = (hash xor (byte.toLong() and MASK)) * PRIME
        }
        return hash
    }

    private fun step(
        hash: Long,
        value: Long,
    ): Long {
        var next = hash
        var shift = 0
        while (shift < BITS) {
            next = (next xor ((value ushr shift) and MASK)) * PRIME
            shift += SHIFT
        }
        return next
    }
}
