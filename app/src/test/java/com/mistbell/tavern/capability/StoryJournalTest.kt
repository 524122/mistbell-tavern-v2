package com.mistbell.tavern.capability

import com.mistbell.tavern.story.RainyBookstoreStory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 故事记录怎么写给玩家看。
 *
 * 经历、线索、状态变化与判定历史都只写宿主记下的东西：
 * 别的分支的事实不出现，没揭示的线索不出现，判定句照抄不改。
 */
class StoryJournalTest {
    private val story = RainyBookstoreStory.definition
    private val rows =
        PlaySheet.rows(
            listOf(
                StateCell(RainyBookstoreStory.KEY_VIGOR, "75"),
                StateCell(RainyBookstoreStory.KEY_CLUE_BELL, "true"),
                StateCell(RainyBookstoreStory.KEY_TRACKS_VISIBLE, "false"),
            ),
            story.keys,
        )

    @Test
    fun experienceKeepsTheOrderAndUsesTheDefinitionLabels() {
        val sections = StoryJournal.sections(records(), rows, story)

        val experience = sections.first { it.kind == StoryJournalSectionKind.EXPERIENCE }
        assertEquals(
            listOf("翻看旧账本：已发现：钟声线索", "雨夜书店 → 森林岔路"),
            experience.lines,
        )
    }

    @Test
    fun changesShowTheOldValueTheNewValueAndTheRange() {
        val sections = StoryJournal.sections(records(), rows, story)

        val changes = sections.first { it.kind == StoryJournalSectionKind.CHANGES }
        assertEquals(listOf("体力 80 → 75（0–100）"), changes.lines)
    }

    @Test
    fun cluesOnlyListRevealedKeys() {
        val sections = StoryJournal.sections(records(), rows, story)

        val clues = sections.first { it.kind == StoryJournalSectionKind.CLUES }
        assertEquals(listOf("钟声线索 有"), clues.lines)
    }

    @Test
    fun checksQuoteTheHostSentence() {
        val sections = StoryJournal.sections(records(), rows, story)

        val checks = sections.first { it.kind == StoryJournalSectionKind.CHECKS }
        assertEquals(listOf("辨认足迹：掷出 2，调整 +8，难度 12，失败。体力 80 改为 75。"), checks.lines)
    }

    @Test
    fun anActionSentenceThatAlreadyNamesTheActionIsNotRepeated() {
        val records =
            listOf(
                PlayRecord(
                    kind = PlayRecordKind.ACTION,
                    path = "forest.read_tracks",
                    value = "辨认足迹：掷出 2，调整 +8，难度 12，失败。",
                    reason = "辨认足迹",
                ),
            )

        val sections = StoryJournal.sections(records, emptyList(), story)

        val experience = sections.first { it.kind == StoryJournalSectionKind.EXPERIENCE }
        assertEquals(listOf("辨认足迹：掷出 2，调整 +8，难度 12，失败。"), experience.lines)
    }

    @Test
    fun emptySectionsAreOmitted() {
        val sections = StoryJournal.sections(emptyList(), emptyList(), null)

        assertTrue(sections.isEmpty())
    }

    @Test
    fun anOrdinaryCardHasNoClueSection() {
        val sections = StoryJournal.sections(records(), rows, null)

        assertFalse(sections.any { it.kind == StoryJournalSectionKind.CLUES })
        assertTrue(sections.any { it.kind == StoryJournalSectionKind.EXPERIENCE })
    }

    private fun records(): List<PlayRecord> =
        listOf(
            PlayRecord(
                kind = PlayRecordKind.ACTION,
                path = "bookstore.look_ledger",
                value = "已发现：钟声线索",
                reason = "翻看旧账本",
            ),
            PlayRecord(kind = PlayRecordKind.SCENE, path = "bookstore", value = "forest"),
            PlayRecord(kind = PlayRecordKind.CELL, path = RainyBookstoreStory.KEY_VIGOR, value = "75"),
            PlayRecord(
                kind = PlayRecordKind.CHECK,
                value = "体力 80 改为 75。",
                check =
                    StoredCheck(
                        roll = 2,
                        difficulty = 12,
                        modifier = 8,
                        success = false,
                        changes = "体力 80 改为 75。",
                        id = 1,
                        name = "辨认足迹",
                    ),
            ),
        )
}
