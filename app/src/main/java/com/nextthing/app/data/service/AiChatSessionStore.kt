package com.nextthing.app.data.service

import androidx.annotation.Keep
import com.nextthing.app.data.preferences.TokenManager
import com.nextthing.app.domain.repository.SyncRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import retrofit2.HttpException
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Keep
data class AiChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val fromUser: Boolean,
    val deliveryNote: String? = null
)

@Keep
internal data class AiChatConversation(
    val id: String = "chat-${UUID.randomUUID()}",
    val title: String = "新会话",
    val updatedAt: Long = System.currentTimeMillis(),
    val input: String = "",
    val messages: List<AiChatMessage> = emptyList(),
    val busy: Boolean = false,
    val progress: String? = null,
    val notice: String? = null,
    val pendingUserId: String? = null,
    val pendingReplyId: String? = null
)

data class AiChatConversationSummary(
    val id: String,
    val title: String,
    val updatedAt: Long,
    val busy: Boolean
)

data class AiChatState(
    val authLoading: Boolean = true,
    val loggedIn: Boolean = false,
    val historyReady: Boolean = false,
    val activeConversationId: String? = null,
    val conversations: List<AiChatConversationSummary> = emptyList(),
    val input: String = "",
    val messages: List<AiChatMessage> = emptyList(),
    val busy: Boolean = false,
    val progress: String? = null,
    val notice: String? = null
)

/** 所有可变会话状态在主线程更新，异步回调按账号代次与会话 ID 定位。 */
@Singleton
class AiChatSessionStore @Inject constructor(
    private val client: BackendAiRunClient,
    tokenManager: TokenManager,
    private val syncRepository: SyncRepository,
    private val history: AiChatHistoryStorage
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(AiChatState())
    val state = _state.asStateFlow()
    private val conversations = linkedMapOf<String, AiChatConversation>()
    private val jobs = mutableMapOf<String, Job>()
    private var userId: Long? = null
    private var activeId: String? = null
    private var generation = 0L
    private var historyReady = false
    private var saveJob: Job? = null
    private var dirty = false
    private var storageNotice: String? = null

    init {
        scope.launch {
            combine(tokenManager.serverUserId, tokenManager.accessToken) { id, token ->
                id.takeIf { !token.isNullOrBlank() }
            }.distinctUntilChanged().collect { id ->
                if (_state.value.authLoading || userId != id) loadAccount(id)
            }
        }
    }

    private suspend fun loadAccount(id: Long?) {
        val oldOwner = userId
        val oldArchive = if (historyReady) snapshot() else null
        historyReady = false
        generation++
        val epoch = generation
        _state.value = AiChatState(loggedIn = id != null)
        jobs.values.toList().forEach { it.cancel() }
        jobs.clear()
        saveJob?.cancelAndJoin()
        saveJob = null
        dirty = false
        if (oldOwner != null && oldArchive != null) {
            try { history.save(oldOwner, oldArchive) }
            catch (error: CancellationException) { throw error }
            catch (_: Exception) { /* 保留原文件，后续登录时仍可读取最后一次成功保存的内容。 */ }
        }
        userId = id
        conversations.clear()
        activeId = null
        historyReady = false
        storageNotice = null
        if (id == null) {
            _state.value = AiChatState(authLoading = false)
            return
        }
        try {
            val archive = history.load(id)
            if (epoch != generation) return
            archive.conversations.forEach { stored ->
                val recovered = if (stored.busy) stored.copy(
                    busy = false,
                    progress = null,
                    notice = if (stored.pendingUserId != null)
                        "上次请求被中断，服务端可能已经处理。请先同步核对任务，不要直接重复提交。"
                    else "上次同步未完成，可重新同步任务。",
                    messages = stored.messages.map { row ->
                        when (row.id) {
                            stored.pendingUserId -> row.copy(deliveryNote = "上次请求结果未确认")
                            stored.pendingReplyId -> row.copy(deliveryNote = "上次回复可能未完成")
                            else -> row
                        }
                    },
                    pendingUserId = null,
                    pendingReplyId = null
                ) else stored
                conversations[recovered.id] = recovered
            }
            activeId = archive.activeId?.takeIf { conversations.containsKey(it) }
                ?: conversations.values.maxByOrNull { it.updatedAt }?.id
            if (activeId == null) {
                val empty = AiChatConversation()
                conversations[empty.id] = empty
                activeId = empty.id
            }
            historyReady = true
            publish()
            scheduleSave()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            if (epoch == generation) {
                storageNotice = "本机会话记录读取失败，原文件已保留。请重试加载。"
                publish()
            }
        }
    }

    fun retryHistory() {
        if (userId != null && !historyReady && !_state.value.authLoading) {
            scope.launch { loadAccount(userId) }
        }
    }

    private fun snapshot() = AiChatArchive(activeId = activeId, conversations = conversations.values.toList())

    private fun publish() {
        val current = conversations[activeId]
        _state.value = AiChatState(
            authLoading = false, loggedIn = userId != null, historyReady = historyReady,
            activeConversationId = activeId,
            conversations = conversations.values
                .filter { it.messages.isNotEmpty() || it.input.isNotBlank() }
                .sortedByDescending { it.updatedAt }
                .map { AiChatConversationSummary(it.id, it.title, it.updatedAt, it.busy) },
            input = current?.input.orEmpty(), messages = current?.messages.orEmpty(),
            busy = current?.busy ?: false, progress = current?.progress,
            notice = storageNotice ?: current?.notice
        )
    }

    // 流式回复按节奏保存快照，避免每个 token 都写磁盘。
    private fun scheduleSave() {
        if (!historyReady) return
        dirty = true
        if (saveJob?.isActive == true) return
        val owner = userId ?: return
        val epoch = generation
        saveJob = scope.launch {
            while (dirty && epoch == generation) {
                delay(400)
                dirty = false
                try {
                    history.save(owner, snapshot())
                    if (epoch == generation && storageNotice != null) {
                        storageNotice = null
                        publish()
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    if (epoch == generation) {
                        storageNotice = "本机会话保存失败，当前内容仍在内存中。请检查存储空间。"
                        publish()
                    }
                }
            }
        }
    }

    private suspend fun persistNow(epoch: Long) {
        saveJob?.cancelAndJoin()
        saveJob = null
        if (epoch != generation) throw CancellationException()
        val owner = userId ?: throw CancellationException()
        dirty = false
        history.save(owner, snapshot())
    }

    private fun change(id: String, epoch: Long = generation, transform: (AiChatConversation) -> AiChatConversation) {
        if (epoch != generation) return
        val current = conversations[id] ?: return
        conversations[id] = transform(current)
        publish()
        scheduleSave()
    }

    fun updateInput(text: String) {
        if (!historyReady) return
        val id = activeId ?: return
        if (conversations[id]?.busy == true) return
        change(id) {
            it.copy(
                input = text.take(MAX_INPUT),
                title = if (it.messages.isEmpty()) text.trim().lineSequence().first().take(28).ifBlank { "新会话" } else it.title,
                updatedAt = System.currentTimeMillis()
            )
        }
    }

    fun selectConversation(id: String) {
        if (!historyReady || !conversations.containsKey(id)) return
        activeId = id
        publish()
        scheduleSave()
    }

    fun newConversation() {
        if (!historyReady) return
        val empty = conversations.values.firstOrNull {
            it.messages.isEmpty() && it.input.isBlank() && !it.busy
        } ?: AiChatConversation().also { conversations[it.id] = it }
        activeId = empty.id
        publish()
        scheduleSave()
    }

    fun send(suggestion: String? = null) {
        val id = activeId ?: return
        val current = conversations[id] ?: return
        val text = (suggestion ?: current.input).trim().take(MAX_INPUT)
        if (!historyReady || current.busy || text.isEmpty()) return
        val epoch = generation
        val message = AiChatMessage(text = text, fromUser = true)
        val replyId = UUID.randomUUID().toString()
        change(id) {
            it.copy(
                title = if (it.messages.none { row -> row.fromUser }) text.lineSequence().first().take(28) else it.title,
                updatedAt = System.currentTimeMillis(), input = "", messages = it.messages + message,
                busy = true, progress = "正在同步任务…", notice = null,
                pendingUserId = message.id, pendingReplyId = replyId
            )
        }
        jobs[id] = scope.launch {
            var submitted = false
            var replied = false
            try {
                withTimeout(150_000L) {
                    // 先保存请求标记，进程中断后提示核对结果，不自动重发写操作。
                    persistNow(epoch)
                    val before = syncRepository.sync().getOrThrow()
                    check(before.conflicts.isEmpty()) { "任务存在同步冲突，请先到同步页面处理" }
                    change(id, epoch) { it.copy(progress = "AI 正在处理，请稍候…") }
                    submitted = true
                    val reply = client.complete(text, id) { partial ->
                        withContext(Dispatchers.Main.immediate) {
                            if (partial.isNotBlank()) change(id, epoch) { conversation ->
                                val row = AiChatMessage(id = replyId, text = partial, fromUser = false)
                                conversation.copy(
                                    messages = upsertReply(conversation.messages, row), progress = "正在回复…"
                                )
                            }
                        }
                    }
                    if (epoch != generation) return@withTimeout
                    replied = true
                    change(id, epoch) {
                        it.copy(
                            messages = upsertReply(it.messages, AiChatMessage(replyId, reply, false)),
                            progress = "正在更新任务…", updatedAt = System.currentTimeMillis()
                        )
                    }
                    val after = syncRepository.sync().getOrThrow()
                    change(id, epoch) {
                        it.copy(notice = if (after.conflicts.isEmpty()) null
                            else "回复已收到，但任务存在同步冲突，请到同步页面处理。")
                    }
                }
            } catch (error: Exception) {
                if (error is CancellationException && error !is TimeoutCancellationException) throw error
                val reason = when (error) {
                    is TimeoutCancellationException -> "等待超时"
                    is HttpException -> when (error.code()) {
                        401, 403 -> "登录状态已失效或无访问权限，请重新登录"
                        429 -> "请求过于频繁，请稍后再试"
                        else -> "服务端请求失败（${error.code()}）"
                    }
                    is IOException -> "网络或本地存储暂不可用"
                    else -> error.message ?: "处理失败"
                }
                change(id, epoch) {
                    it.copy(
                        notice = when {
                            replied -> "回复已收到，但任务刷新失败：$reason。可点击“同步任务”，无需重发消息。"
                            submitted -> "$reason。服务端可能仍在处理；请先同步核对任务，避免重复创建。"
                            else -> "消息尚未发送：$reason。处理后可再次发送。"
                        },
                        input = if (replied) it.input else text,
                        messages = if (replied) it.messages else it.messages.map { row ->
                            when (row.id) {
                                message.id -> row.copy(deliveryNote = if (submitted) "结果未确认" else "未发送")
                                replyId -> row.copy(deliveryNote = "回复未完成，请先核对任务结果")
                                else -> row
                            }
                        }
                    )
                }
            } finally {
                if (epoch == generation) {
                    change(id, epoch) {
                        it.copy(busy = false, progress = null, pendingUserId = null, pendingReplyId = null)
                    }
                    jobs.remove(id)
                    try { persistNow(epoch) }
                    catch (error: CancellationException) { throw error }
                    catch (_: Exception) {
                        storageNotice = "本机会话保存失败，当前内容仍在内存中。请检查存储空间。"
                        publish()
                    }
                }
            }
        }
    }

    fun syncTasks() {
        val id = activeId ?: return
        val current = conversations[id] ?: return
        if (!historyReady || current.busy) return
        val epoch = generation
        change(id) { it.copy(busy = true, progress = "正在同步任务…", notice = null) }
        jobs[id] = scope.launch {
            try {
                val result = syncRepository.sync().getOrThrow()
                change(id, epoch) {
                    it.copy(notice = if (result.conflicts.isEmpty()) "任务已同步，可到任务页核对。"
                        else "任务存在同步冲突，请到同步页面处理。")
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                change(id, epoch) { it.copy(notice = "同步失败，请检查登录和网络后重试。") }
            } finally {
                if (epoch == generation) {
                    change(id, epoch) { it.copy(busy = false, progress = null) }
                    jobs.remove(id)
                }
            }
        }
    }

    private fun upsertReply(messages: List<AiChatMessage>, reply: AiChatMessage): List<AiChatMessage> =
        if (messages.any { it.id == reply.id }) messages.map { if (it.id == reply.id) reply else it }
        else messages + reply

    companion object { const val MAX_INPUT = 4000 }
}
