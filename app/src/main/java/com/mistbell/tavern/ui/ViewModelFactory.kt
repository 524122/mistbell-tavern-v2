package com.mistbell.tavern.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider

/**
 * ViewModel 工厂。
 *
 * 不引 Hilt，所以 ViewModel 的依赖由调用方显式传进来：
 * 容器在 Activity 或页面里取到具体的仓库，再交给工厂。
 */
fun viewModelFactory(initializer: () -> ViewModel): ViewModelProvider.Factory =
    object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = initializer() as T
    }
