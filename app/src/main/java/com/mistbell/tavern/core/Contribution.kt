package com.mistbell.tavern.core

/**
 * 一段要放进提示词的文本。
 *
 * 拆开是为了参数个数停在阈值内。席位和顺序决定排哪，正文决定写什么。
 */
data class Piece(
    val label: String,
    val source: String,
    val kind: String,
    val text: String,
    val role: String,
)

/**
 * 这段最后进不进提示词。
 *
 * 世界书命中了但超预算时 included 为 false，溯源仍要留下，并带上丢掉的原因。
 * 历史段带消息 id，账本只存引用，不把正文再抄一份。
 */
data class Fate(
    val included: Boolean = true,
    val dropNote: String? = null,
    val messageId: Long? = null,
    /**
     * 没注入时的账本决定。空着就是普通丢弃。
     * 揭示和另一条分支要单独的值，不能和超预算混成同一种 dropped。
     */
    val decision: String? = null,
)

/** 一个贡献者交出来的一条。裁决器只看席位、顺序和有没有被丢掉。 */
data class Contribution(
    val slot: Slot,
    val order: Int,
    val piece: Piece,
    val fate: Fate = Fate(),
)
