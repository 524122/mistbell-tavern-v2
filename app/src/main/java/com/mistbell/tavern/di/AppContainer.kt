package com.mistbell.tavern.di

import android.content.Context
import com.mistbell.tavern.data.local.AppDatabase
import com.mistbell.tavern.data.repository.SettingsRepository

/**
 * 手工依赖注入容器（不引 Hilt）。
 *
 * 约定：容器只在 Application、Activity 与 ViewModel 工厂里取用；
 * 业务代码只依赖构造参数，不回头找容器。
 */
class AppContainer(context: Context) {
    private val appContext: Context = context.applicationContext

    val database: AppDatabase by lazy { AppDatabase.build(appContext) }

    val settingsRepository: SettingsRepository by lazy { SettingsRepository(database.settingsDao()) }
}
