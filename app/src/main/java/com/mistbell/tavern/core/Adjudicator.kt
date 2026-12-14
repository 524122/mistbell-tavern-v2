package com.mistbell.tavern.core

/**
 * 裁决结果。丢掉的条目保持贡献者交来的顺序，不跟席位混在一起。
 *
 * 现在的溯源把超预算的世界书统一放在整段提示词最后。打乱这个顺序，旧测试会对不上。
 */
data class OrderedContributions(
    val included: List<Contribution>,
    val dropped: List<Contribution>,
)

/**
 * 把贡献排成稳定的顺序。
 *
 * 同一份输入必须得到同一份提示词：先席位序号，再贡献者给的顺序，最后用来源字符串打破并列。
 */
object Adjudicator {
    fun order(contributions: List<Contribution>): OrderedContributions {
        val included =
            contributions
                .filter { it.fate.included }
                .sortedWith(compareBy({ it.slot.order }, { it.order }, { it.piece.source }))
        val dropped = contributions.filterNot { it.fate.included }
        return OrderedContributions(included, dropped)
    }
}
