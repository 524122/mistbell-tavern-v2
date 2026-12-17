package com.mistbell.tavern.ui.chat

import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.interop.WorldBookParser
import com.mistbell.tavern.data.repository.WorldBookRepository

/**
 * v2 时代导入的卡，世界书还躺在 card_json 里：这里补进表，之后一律按表取。
 *
 * 幂等：表里已经有就不动，免得把之后重新导入的内容冲掉。
 */
internal suspend fun backfillWorldBook(
    card: CharacterCard,
    characterId: Long,
    books: WorldBookRepository,
) {
    val embedded = card.characterBook?.let { WorldBookParser.parse(it) } ?: return
    books.ensureForCharacter(characterId, embedded)
}
