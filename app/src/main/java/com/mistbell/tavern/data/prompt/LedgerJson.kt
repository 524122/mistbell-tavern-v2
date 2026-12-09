package com.mistbell.tavern.data.prompt

import com.mistbell.tavern.core.Ledger
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 账本进出 Room 的 JSON。读失败当没有账本，面板再退回消息上的旧溯源。 */
object LedgerJson {
    private val json = Json { encodeDefaults = true }
    private val serializer = Ledger.serializer()

    fun encode(ledger: Ledger): String = json.encodeToString(serializer, ledger)

    fun decode(raw: String): Ledger? = runCatching { json.decodeFromString(serializer, raw) }.getOrNull()
}
