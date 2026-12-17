package com.mistbell.tavern.capability.scene

/** 行动行与结算后的短句。放在这里是不靠 Compose 也能核对提示与不泄露隐藏条件。 */
object ActionCopy {
    const val STALE = "现在做不了这个行动，已刷新。"
    const val RESULT_KEPT = "结果已保留，可继续故事。"

    /** 只收作者明确写进 reveals 的键的玩家可读名字。 */
    fun revealed(labels: List<String>): String = "已发现：" + labels.joinToString("、")
}
