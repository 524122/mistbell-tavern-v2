package com.mistbell.tavern.data.local

/**
 * Room 迁移集合。
 *
 * 不使用 fallbackToDestructiveMigration：漏迁移时它会静默清库，
 * 用户的聊天记录就没了（旧仓库踩过这个坑）。
 */
object Migrations {
    val MIGRATION_1_2 = Migration1To2()

    val MIGRATION_2_3 = Migration2To3()

    val MIGRATION_3_4 = Migration3To4()

    val MIGRATION_4_5 = Migration4To5()

    val MIGRATION_5_6 = Migration5To6()

    val MIGRATION_6_7 = Migration6To7()

    val MIGRATION_7_8 = Migration7To8()

    val MIGRATION_8_9 = Migration8To9()
}
