package com.mistbell.tavern

import android.net.Uri
import android.os.Process
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.ui.character.CharacterListViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * 导入途中进程被杀，会不会留下半成品角色。
 *
 * 为什么要真的杀进程：角色行与世界书写在同一个 Room 事务里，立绘在事务提交前就落到了磁盘。
 * 只有真把进程打死，才验得出"提交前被杀"时 SQLite 会不会回滚、
 * 启动时的孤儿立绘清理会不会把没主人的图删掉。只读代码看不出真机上的时序。
 *
 * 杀进程的窗口有两个，都要等启动清理结束再放文件，免得正在扫的那一轮把刚放进去的文件删掉：
 * - [killedInsideTransaction]：暂存已经落盘，事务还没提交；
 * - [killedAfterPublish]：正式立绘已经改好名，事务还没提交。
 * [killedDuringImport] 在导入途中按给定延迟把进程杀掉（这个用例"失败"是预期结果）。
 * [stateIsConsistentAfterRestart] 重新起来后只检查标记里的那一次。标记里的文件名可以是暂存，也可以是已经改好名的正式文件。
 */
@RunWith(AndroidJUnit4::class)
class ImportKillTest {
    @Test
    fun killedDuringImport() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val cardFile = File(context.filesDir, CARD_FILE_NAME)
            assumeTrue("先把原卡放到 " + cardFile.absolutePath, cardFile.isFile)
            val container = (context.applicationContext as MistbellApplication).container
            assumeTrue("这个用例会杀掉进程，得显式要求才跑", killRequested())
            val viewModel =
                CharacterListViewModel(
                    container.characterRepository,
                    container.worldBookRepository,
                    container.avatarStore,
                    awaitImportReady = container::awaitImportRecovery,
                )
            val collector = launch { viewModel.characters.collect { } }
            val delayMs =
                InstrumentationRegistry.getArguments().getString(KILL_DELAY_ARG)?.toIntOrNull()
                    ?: DEFAULT_KILL_DELAY
            Log.i(TAG, "导入开始，$delayMs ms 后杀进程")

            val killer =
                Thread {
                    Thread.sleep(delayMs.toLong())
                    Log.i(TAG, "杀进程")
                    Process.killProcess(Process.myPid())
                }
            killer.start()

            // 导入在 viewModelScope 里跑；这里通常等不到它结束，进程会先被杀。
            viewModel.importCard(context.contentResolver, Uri.fromFile(cardFile))
            delay(AFTER_IMPORT_WAIT)
            Log.i(TAG, "导入跑完了，没被杀掉")
            collector.cancel()
        }

    /**
     * 确定性地复现最危险的那个瞬间：这次导入的立绘已经在磁盘上，角色行已经插进事务，事务还没提交。
     *
     * 杀进程的时机放在立绘确认落盘之后。提前杀的话，重启后同样看不到角色和孤儿文件，
     * 用例会通过，却没有验到清理。id 和暂存文件名写进标记文件再杀，重启后只查这一次。
     */
    @Test
    fun killedInsideTransaction() {
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val cardFile = File(context.filesDir, CARD_FILE_NAME)
            assumeTrue("先把原卡放到 " + cardFile.absolutePath, cardFile.isFile)
            val container = (context.applicationContext as MistbellApplication).container
            assumeTrue("这个用例会杀掉进程，得显式要求才跑", killRequested())
            container.awaitImportRecovery()
            val staged = container.avatarStore.stage(cardFile.readBytes())
            val marker = File(context.filesDir, VICTIM_FILE_NAME)
            try {
                container.characterRepository.transaction {
                    val id =
                        container.characterRepository.save(
                            CharacterEntity(
                                name = TRANSACTION_VICTIM,
                                cardJson = "{}",
                                createdAt = 0L,
                                updatedAt = 0L,
                            ),
                        )
                    check(staged.file.isFile) { "立绘还没落盘" }
                    writeMarker(marker, id, staged.file.name)
                    Log.i(TAG, "立绘已落盘，事务未提交，id=$id")
                    Process.killProcess(Process.myPid())
                    error("进程没有在事务提交前结束")
                }
            } finally {
                // 杀进程失败才会走到这里。事务已回滚，只清这次自己的暂存和标记。
                staged.discard()
                marker.delete()
            }
        }
    }

    /**
     * 正式文件已经改好名、事务还没提交。只删 `stage-` 文件的恢复逻辑验不到这个窗口：
     * 重启后按角色 id 去找图，本来就找不到，用例会通过。
     */
    @Test
    fun killedAfterPublish() {
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val cardFile = File(context.filesDir, CARD_FILE_NAME)
            assumeTrue("先把原卡放到 " + cardFile.absolutePath, cardFile.isFile)
            val container = (context.applicationContext as MistbellApplication).container
            assumeTrue("这个用例会杀掉进程，得显式要求才跑", killRequested())
            container.awaitImportRecovery()
            val staged = container.avatarStore.stage(cardFile.readBytes())
            val marker = File(context.filesDir, VICTIM_FILE_NAME)
            try {
                container.characterRepository.transaction {
                    val id =
                        container.characterRepository.save(
                            CharacterEntity(
                                name = TRANSACTION_VICTIM,
                                cardJson = "{}",
                                createdAt = 0L,
                                updatedAt = 0L,
                                portraitKey = staged.key,
                            ),
                        )
                    staged.publish()
                    val published = File(context.filesDir, AVATAR_DIR + "/" + staged.key + PNG_SUFFIX)
                    check(published.isFile) { "正式立绘还没改名" }
                    check(!staged.file.exists()) { "暂存文件还在" }
                    writeMarker(marker, id, published.name)
                    Log.i(TAG, "正式立绘已改名，事务未提交，id=$id key=" + staged.key)
                    Process.killProcess(Process.myPid())
                    error("进程没有在事务提交前结束")
                }
            } finally {
                staged.discard()
                marker.delete()
            }
        }
    }

    @Test
    fun stateIsConsistentAfterRestart() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val container = (context.applicationContext as MistbellApplication).container
            val marker = File(context.filesDir, VICTIM_FILE_NAME)
            assumeTrue("先跑一个杀进程用例，让它留下这次角色的标记", marker.isFile)
            // 清理在后台跑。等它结束再看文件，不然会把还没扫到的暂存误判成没清掉。
            container.awaitImportRecovery()
            val recorded = marker.readText(Charsets.UTF_8).lines()
            val id = recorded.first().toLong()
            val portraitName = recorded.getOrElse(1) { "" }
            assertTrue(
                "标记里的立绘名不是这次导入的文件",
                portraitName.endsWith(PNG_SUFFIX) &&
                    portraitName != PNG_SUFFIX &&
                    !portraitName.contains("/") &&
                    !portraitName.contains("\\"),
            )
            val entity = container.characterRepository.get(id)
            Log.i(TAG, "victim id=$id name=" + entity?.name + " portrait=$portraitName")
            assertTrue("事务里被杀的测试角色还在", entity?.name != TRANSACTION_VICTIM)
            val avatarDir = File(context.filesDir, AVATAR_DIR)
            // 标记里的文件名是这次导入自己的。角色行没留下时，这份文件也不该还在。
            assertTrue("启动清理没有删掉 " + portraitName, !File(avatarDir, portraitName).exists())
            // id 已经被别人用了就不动那一行可能留下的旧文件名。只有回滚后的空位才检查。
            if (entity == null) {
                assertTrue("回滚后的 id 还留着立绘", !File(avatarDir, id.toString() + PNG_SUFFIX).exists())
                assertTrue("回滚后的 id 还留着临时文件", !File(avatarDir, id.toString() + PNG_SUFFIX + ".tmp").exists())
            }
            marker.delete()
        }

    /** 标记先落盘再杀进程，重启后的进程才读得到这次的 id。 */
    private fun writeMarker(
        marker: File,
        id: Long,
        portraitName: String,
    ) {
        FileOutputStream(marker).use { stream ->
            stream.write("$id\n$portraitName".toByteArray(Charsets.UTF_8))
            stream.fd.sync()
        }
    }

    /**
     * 杀进程这件事只能按需触发：默认套件里跑会把整个测试进程打死，后面的用例都没了。
     */
    private fun killRequested(): Boolean = InstrumentationRegistry.getArguments().getString(KILL_ARG) == "true"

    private companion object {
        const val TAG = "ImportKillTest"
        const val CARD_FILE_NAME = "real-card.png"
        const val AVATAR_DIR = "avatars"
        const val VICTIM_FILE_NAME = "import-kill-victim.txt"
        const val KILL_DELAY_ARG = "killDelayMs"
        const val KILL_ARG = "kill"
        const val DEFAULT_KILL_DELAY = 60
        const val TRANSACTION_VICTIM = "事务里被杀"
        const val AFTER_IMPORT_WAIT = 3_000L
        const val PNG_SUFFIX = ".png"
    }
}
