package com.mistbell.tavern.data.interop

import kotlinx.serialization.json.JsonObject

/** 从 `extensions.mistbell` 读出的可见性。对象留在 extras 里，导出仍走透传。 */
internal data class MistbellFields(
    val visibility: EntryVisibility,
    val revealKeys: List<String>,
    val revealBy: RevealBy,
)

/**
 * 不认识的 visibility / reveal_by 按已知、任何人处理，避免把没写这个字段的旧书藏起来。
 */
internal fun JsonObject?.mistbellFields(): MistbellFields {
    val raw = this?.get("mistbell") as? JsonObject
    val visibility =
        if (raw?.jsonText("visibility") == "hidden") {
            EntryVisibility.HIDDEN
        } else {
            EntryVisibility.KNOWN
        }
    val revealBy =
        when (raw?.jsonText("reveal_by")) {
            "player" -> RevealBy.PLAYER
            "character" -> RevealBy.CHARACTER
            else -> RevealBy.ANY
        }
    return MistbellFields(
        visibility = visibility,
        revealKeys = raw?.jsonStringList("reveal_keys") ?: emptyList(),
        revealBy = revealBy,
    )
}
