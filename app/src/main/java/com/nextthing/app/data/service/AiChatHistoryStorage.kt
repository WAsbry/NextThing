package com.nextthing.app.data.service

import android.content.Context
import android.util.AtomicFile
import androidx.annotation.Keep
import com.google.gson.Gson
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Keep
internal data class AiChatArchive(
    val version: Int = 1,
    val activeId: String? = null,
    val conversations: List<AiChatConversation> = emptyList()
)

/** 每个账号一个原子写入文件；不放入系统备份，不修改业务数据库版本。 */
@Singleton
class AiChatHistoryStorage @Inject constructor(
    @ApplicationContext private val context: Context,
    private val gson: Gson
) {
    private val mutex = Mutex()

    private fun file(userId: Long): AtomicFile {
        val directory = File(context.noBackupFilesDir, "ai_chat_history")
        check(directory.isDirectory || directory.mkdirs()) { "无法创建会话目录" }
        return AtomicFile(File(directory, "user_$userId.json"))
    }

    internal suspend fun load(userId: Long): AiChatArchive = withContext(Dispatchers.IO) {
        mutex.withLock {
            val file = file(userId)
            val json = try {
                file.openRead().bufferedReader(Charsets.UTF_8).use { it.readText() }
            } catch (error: java.io.FileNotFoundException) {
                if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) {
                    return@withLock AiChatArchive()
                }
                throw error
            }
            val archive = requireNotNull(gson.fromJson(json, AiChatArchive::class.java))
            require(archive.version == 1) { "不支持的会话文件版本" }
            require(archive.conversations.map { it.id }.distinct().size == archive.conversations.size)
            archive.conversations.forEach { conversation ->
                require(conversation.id.startsWith("chat-") && conversation.id.length <= 64)
                require(conversation.messages.map { it.id }.distinct().size == conversation.messages.size)
            }
            archive
        }
    }

    internal suspend fun save(userId: Long, archive: AiChatArchive) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val file = file(userId)
            val output = file.startWrite()
            try {
                output.write(gson.toJson(archive).toByteArray(Charsets.UTF_8))
                file.finishWrite(output)
            } catch (error: Throwable) {
                file.failWrite(output)
                throw error
            }
        }
    }
}
