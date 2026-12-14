package com.mistbell.tavern

import android.app.Application
import com.mistbell.tavern.di.AppContainer

/**
 * 创建依赖容器，并在后台清掉上次导入中断留下的立绘文件。
 *
 * 清理不挡首屏：打开数据库、读完全部角色 id、扫立绘目录都放在 IO 上。
 * 导入会等这一轮结束再写新的暂存，避免把还没改名的立绘当成孤儿删掉。
 *
 * 刻意不提供 `instance` 之类的全局单例：需要容器的地方从
 * `(application as MistbellApplication).container` 取，避免旧仓库那种
 * "全局 instance 散落几十处" 的结构债。
 */
class MistbellApplication : Application() {
    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        container.startImportRecovery()
    }
}
