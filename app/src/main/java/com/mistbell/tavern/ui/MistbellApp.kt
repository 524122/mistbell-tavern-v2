package com.mistbell.tavern.ui

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.mistbell.tavern.di.AppContainer
import com.mistbell.tavern.ui.character.CharacterEditScreen
import com.mistbell.tavern.ui.character.CharacterListScreen
import com.mistbell.tavern.ui.chat.ChatScreen
import com.mistbell.tavern.ui.settings.BackupScreen
import com.mistbell.tavern.ui.settings.ProviderSettingsScreen

/**
 * 应用骨架：导航图。
 *
 * 页面只拿到具体的仓库与回调，不直接碰容器（容器只在取依赖时用一次）。
 */
@Composable
fun MistbellApp(container: AppContainer) {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = Routes.CHARACTERS) {
        composable(Routes.CHARACTERS) {
            CharacterListScreen(
                container = container,
                onOpenChat = { id -> navController.navigate(Routes.chat(id)) },
                onEdit = { id -> navController.navigate(Routes.editor(id)) },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
            )
        }
        composable(
            route = Routes.EDITOR + "/{" + Routes.ARG_ID + "}",
            arguments = listOf(navArgument(Routes.ARG_ID) { type = NavType.LongType }),
        ) {
            CharacterEditScreen(
                container = container,
                characterId = it.arguments?.getLong(Routes.ARG_ID) ?: 0L,
                onBack = { navController.popBackStack() },
            )
        }
        composable(
            route = Routes.CHAT + "/{" + Routes.ARG_ID + "}",
            arguments = listOf(navArgument(Routes.ARG_ID) { type = NavType.LongType }),
        ) {
            ChatScreen(
                container = container,
                characterId = it.arguments?.getLong(Routes.ARG_ID) ?: 0L,
                onBack = { navController.popBackStack() },
            )
        }
        composable(Routes.SETTINGS) {
            ProviderSettingsScreen(
                container = container,
                onBack = { navController.popBackStack() },
                onOpenBackup = { navController.navigate(Routes.BACKUP) },
            )
        }
        composable(Routes.BACKUP) {
            BackupScreen(
                container = container,
                onBack = { navController.popBackStack() },
            )
        }
    }
}
