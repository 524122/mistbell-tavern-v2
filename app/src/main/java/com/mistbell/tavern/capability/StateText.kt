package com.mistbell.tavern.capability

/** 状态值在界面与结果句里的说法：布尔说有/没有，枚举与集合用固定中文名。 */
object StateText {
    private const val NONE = "（无）"

    fun shown(
        type: StateType,
        value: String,
    ): String {
        return if (type == StateType.BOOLEAN) {
            when (value) {
                "true" -> "有"
                "false" -> "没有"
                else -> value.ifEmpty { NONE }
            }
        } else {
            PlayCopy.shown(value)
        }
    }
}
