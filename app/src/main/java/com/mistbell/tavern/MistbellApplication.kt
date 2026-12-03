package com.mistbell.tavern

import android.app.Application
import com.mistbell.tavern.di.AppContainer

/**
 * 只负责创建依赖容器。
 *
 * 刻意不提供 `instance` 之类的全局单例：需要容器的地方从
 * `(application as MistbellApplication).container` 取，避免旧仓库那种
 * "全局 instance 散落几十处" 的结构债。
 */
class MistbellApplication : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}
