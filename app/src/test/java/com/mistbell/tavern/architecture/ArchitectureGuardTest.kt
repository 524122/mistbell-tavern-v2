package com.mistbell.tavern.architecture

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * core 和 capability 不碰 Android、Room 运行时和 OkHttp。
 *
 * 只看源码里的 import。传进来的类型可以来自 data，只要那一行本身不把框架引进来。
 */
class ArchitectureGuardTest {
    @Test
    fun coreAndCapabilityStayFreeOfFrameworks() {
        val root = sourceRoot()
        val offenders = listOf("core", "capability").flatMap { forbiddenImports(File(root, it), root) }
        assertTrue(offenders.joinToString("\n"), offenders.isEmpty())
    }

    private fun forbiddenImports(
        dir: File,
        root: File,
    ): List<String> {
        return dir
            .walkTopDown()
            .filter { it.extension == "kt" }
            .flatMap { file -> file.readLines().mapNotNull { forbiddenLine(file, root, it) } }
            .toList()
    }

    private fun forbiddenLine(
        file: File,
        root: File,
        line: String,
    ): String? {
        val trimmed = line.trim()
        val blocked = FORBIDDEN.any { trimmed.startsWith(it) }
        return if (blocked) file.relativeTo(root).path + ": " + trimmed else null
    }

    private fun sourceRoot(): File {
        val candidates =
            listOf(
                File("src/main/java/com/mistbell/tavern"),
                File("app/src/main/java/com/mistbell/tavern"),
            )
        return candidates.first { it.isDirectory }
    }

    private companion object {
        val FORBIDDEN = listOf("import android.", "import androidx.", "import okhttp3.")
    }
}
