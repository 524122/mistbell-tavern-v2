package com.mistbell.tavern.core

/**
 * 阶段提示词的摘要。
 *
 * 回放先比这个值。对不上就停，不去解析录制里的模型输出。
 * 抽取和对照都用同一条拼接：系统提示、换行、交给模型的用户文本。
 */
object PhaseDigest {
    fun of(
        system: String,
        user: String,
    ): String {
        return Digest.sha256(system + "\n" + user)
    }
}
