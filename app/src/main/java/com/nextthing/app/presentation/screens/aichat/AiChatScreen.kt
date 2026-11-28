package com.nextthing.app.presentation.screens.aichat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.nextthing.app.data.service.AiChatMessage
import com.nextthing.app.data.service.AiChatState
import com.nextthing.app.presentation.theme.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// 浅色样式对齐 ModernCreateTaskContent；深色模式保留可读的文字和背景。
private data class ChatColors(
    val ink: Color,
    val muted: Color,
    val line: Color,
    val soft: Color,
    val blue: Color
)

@Composable
private fun chatColors(): ChatColors = if (BgPrimary.luminance() < 0.5f) {
    ChatColors(TextPrimary, TextSecondary, Border, BgSecondary, Color(0xFF8DB5FF))
} else {
    ChatColors(
        Color(0xFF171A20), Color(0xFF737A86), Color(0xFFE9ECF2),
        Color(0xFFF5F6F9), Color(0xFF3478F6)
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AiChatScreen(
    onBack: () -> Unit,
    onLogin: () -> Unit,
    onOpenSync: () -> Unit,
    viewModel: AiChatViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val colors = chatColors()
    val listState = key(state.activeConversationId) { rememberLazyListState() }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val uiScope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val keyboardVisible = WindowInsets.isImeVisible
    val latestKeyboardVisible by rememberUpdatedState(keyboardVisible)
    var followLatest by remember(state.activeConversationId) { mutableStateOf(true) }
    var scrollRequest by remember(state.activeConversationId) { mutableIntStateOf(0) }
    var latestMessageHeight by remember(state.activeConversationId) { mutableIntStateOf(0) }
    var listViewportHeight by remember(state.activeConversationId) { mutableIntStateOf(0) }
    val isDragged by listState.interactionSource.collectIsDraggedAsState()
    val latestUserMessageId = state.messages.lastOrNull { it.fromUser }?.id
    var observedUserMessageId by remember(state.activeConversationId) {
        mutableStateOf(latestUserMessageId)
    }

    LaunchedEffect(state.activeConversationId, isDragged) {
        if (isDragged) followLatest = false
    }
    LaunchedEffect(state.activeConversationId, listState.isScrollInProgress, isDragged) {
        if (!latestKeyboardVisible && !listState.isScrollInProgress && !isDragged && !listState.canScrollForward) {
            followLatest = true
        }
    }
    // 主动发送是明确的滚动请求，即使键盘仍打开，也要显示新消息和回复进度。
    // 初次加载或切换会话不算新发送；键盘显隐也不会触发此分支。
    LaunchedEffect(state.activeConversationId, latestUserMessageId) {
        if (latestUserMessageId != null && latestUserMessageId != observedUserMessageId) {
            observedUserMessageId = latestUserMessageId
            followLatest = true
            scrollRequest++
        }
    }
    // 所有滚动由同一个任务执行。按实际消息高度变化跟随，不抢在 Markdown 排版前滚动。
    // 键盘挤压可视区域时继续贴住底部；用户拖动查看历史后，保持其阅读位置。
    LaunchedEffect(state.activeConversationId, state.messages.size, followLatest, isDragged, latestMessageHeight, listViewportHeight, scrollRequest) {
        if (followLatest && !isDragged && state.messages.isNotEmpty()) {
            val expectedItemCount = state.messages.size + 1
            snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it == expectedItemCount }
            withFrameNanos { }
            listState.scrollToItem(expectedItemCount - 1)
        }
    }

    // 外层 Scaffold 提供系统栏安全区；聊天页内不再显示应用底部导航。
    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = !keyboardVisible || drawerState.isOpen,
        drawerContent = {
            ConversationDrawer(
                state = state,
                colors = colors,
                onSelect = { id ->
                    focus.clearFocus()
                    keyboard?.hide()
                    viewModel.selectConversation(id)
                    uiScope.launch { drawerState.close() }
                },
                onNew = {
                    focus.clearFocus()
                    keyboard?.hide()
                    viewModel.newConversation()
                    uiScope.launch { drawerState.close() }
                }
            )
        }
    ) {
        Column(Modifier.fillMaxSize().background(BgPrimary).imePadding()) {
            Surface(color = BgCard) {
                Column {
                    Box(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 12.dp)) {
                        Text(
                            "NextThing",
                            modifier = Modifier.align(Alignment.Center).padding(horizontal = 80.dp, vertical = 16.dp),
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.ink,
                            textAlign = TextAlign.Center
                        )
                        IconButton(
                            onClick = {
                                focus.clearFocus()
                                keyboard?.hide()
                                uiScope.launch { drawerState.open() }
                            },
                            modifier = Modifier.align(Alignment.CenterStart).size(48.dp)
                        ) { Icon(Icons.Default.Menu, contentDescription = "打开会话列表", tint = colors.ink) }
                        TextButton(
                            onClick = { keyboard?.hide(); focus.clearFocus(); onBack() },
                            modifier = Modifier.align(Alignment.CenterEnd).heightIn(min = 48.dp),
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = colors.ink,
                                disabledContentColor = colors.muted.copy(alpha = 0.5f)
                            )
                        ) { Text("返回", fontSize = 14.sp) }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = colors.line)
                }
            }

            if (state.authLoading || !state.loggedIn) {
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (state.authLoading) {
                        CircularProgressIndicator(Modifier.size(24.dp), color = colors.blue, strokeWidth = 2.dp)
                    } else {
                        Text("登录后，开始对话", color = colors.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(10.dp))
                        Text("查询任务、安排计划，修改前由你确认。", color = colors.muted, fontSize = 13.sp, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(24.dp))
                        Button(
                            onClick = onLogin,
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = RoundedCornerShape(24.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = colors.ink, contentColor = BgCard)
                        ) { Text("去登录") }
                    }
                }
            } else if (!state.historyReady) {
                Column(
                    Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(state.notice ?: "会话加载失败", color = colors.muted, textAlign = TextAlign.Center)
                    TextButton(onClick = viewModel::retryHistory) { Text("重新加载") }
                }
            } else {
                if (state.messages.isEmpty()) {
                    Column(
                        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text("有什么任务需要帮忙？", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = colors.ink)
                        Spacer(Modifier.height(10.dp))
                        Text("查询、安排或调整任务，都可以从这里开始。", color = colors.muted, fontSize = 13.sp, lineHeight = 20.sp)
                        Spacer(Modifier.height(24.dp))
                        listOf("查看未完成任务", "安排今天的任务", "总结近期完成情况").forEach { prompt ->
                            Surface(
                                onClick = { viewModel.updateInput(prompt) },
                                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                                shape = RoundedCornerShape(16.dp),
                                color = BgCard,
                                border = BorderStroke(1.dp, colors.line)
                            ) {
                                Text(
                                    prompt, modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 14.dp),
                                    color = colors.ink, fontSize = 14.sp
                                )
                            }
                        }
                    }
                } else {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().onSizeChanged { listViewportHeight = it.height },
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            items(state.messages, key = { it.id }) { message ->
                                ChatBubble(message, colors) { height ->
                                    // Markdown 后台解析完成后，按实际内容高度继续跟随最新回复。
                                    if (message.id == state.messages.lastOrNull()?.id) latestMessageHeight = height
                                }
                            }
                            // 固定底部项，结束回复只移除提示内容，保留相同的底部留白。
                            // 避免删掉整个进度项后列表总高度骤减，造成阅读位置回跳。
                            item(key = "conversation_end") {
                                Box(Modifier.fillMaxWidth().height(40.dp), contentAlignment = Alignment.CenterStart) {
                                    if (state.busy) Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        CircularProgressIndicator(Modifier.size(14.dp), color = colors.blue, strokeWidth = 2.dp)
                                        Spacer(Modifier.width(10.dp))
                                        Text(state.progress ?: "正在处理…", color = colors.muted, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                        if (!keyboardVisible && !followLatest && listState.canScrollForward) {
                            FilledTonalButton(
                                onClick = { followLatest = true; scrollRequest++ },
                                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = colors.ink, contentColor = BgCard
                                )
                            ) { Text("回到最新", fontSize = 12.sp) }
                        }
                    }
                }

                state.notice?.let { notice ->
                    Surface(
                        color = colors.soft,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, colors.line),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        Column(Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState()).padding(12.dp)) {
                            SelectionContainer { Text(notice, color = colors.ink, fontSize = 12.sp, lineHeight = 18.sp) }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(
                                    onClick = viewModel::syncTasks, enabled = !state.busy,
                                    colors = ButtonDefaults.textButtonColors(contentColor = colors.blue)
                                ) { Text("同步任务", fontSize = 12.sp) }
                                TextButton(
                                    onClick = onOpenSync, enabled = !state.busy,
                                    colors = ButtonDefaults.textButtonColors(contentColor = colors.muted)
                                ) { Text("查看同步", fontSize = 12.sp) }
                            }
                        }
                    }
                }

                ChatComposer(
                    text = state.input,
                    busy = state.busy,
                    colors = colors,
                    onTextChange = viewModel::updateInput,
                    onSend = { viewModel.send() }
                )
            }
        }
    }
    BackHandler {
        when {
            keyboardVisible -> { keyboard?.hide(); focus.clearFocus() }
            drawerState.isOpen -> uiScope.launch { drawerState.close() }
            else -> onBack()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConversationDrawer(
    state: AiChatState,
    colors: ChatColors,
    onSelect: (String) -> Unit,
    onNew: () -> Unit
) {
    val width = (LocalConfiguration.current.screenWidthDp.dp * 0.82f).coerceAtMost(360.dp)
    val today = LocalDate.now()
    val groups = state.conversations.groupBy { conversation ->
        val date = Instant.ofEpochMilli(conversation.updatedAt).atZone(ZoneId.systemDefault()).toLocalDate()
        when (date) {
            today -> "今天"
            today.minusDays(1) -> "昨天"
            else -> "更早"
        }
    }
    ModalDrawerSheet(
        modifier = Modifier.width(width).fillMaxHeight(),
        drawerContainerColor = BgCard,
        windowInsets = WindowInsets(0, 0, 0, 0)
    ) {
        Text(
            "会话记录", Modifier.padding(horizontal = 20.dp, vertical = 20.dp),
            fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.ink
        )
        HorizontalDivider(color = colors.line, thickness = 0.5.dp)
        if (state.conversations.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    if (state.authLoading) "正在加载…" else if (!state.loggedIn) "登录后查看会话" else "还没有会话",
                    color = colors.muted, fontSize = 14.sp
                )
            }
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                groups.forEach { (label, conversations) ->
                    item(key = "group_$label") {
                        Text(label, Modifier.padding(horizontal = 8.dp, vertical = 10.dp), color = colors.muted, fontSize = 12.sp)
                    }
                    items(conversations, key = { it.id }) { conversation ->
                        val selected = conversation.id == state.activeConversationId
                        Surface(
                            onClick = { onSelect(conversation.id) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) colors.blue.copy(alpha = 0.09f) else BgCard,
                            border = if (selected) BorderStroke(1.dp, colors.blue.copy(alpha = 0.18f)) else null
                        ) {
                            Column(Modifier.heightIn(min = 52.dp).padding(12.dp)) {
                                Text(
                                    conversation.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    fontSize = 14.sp, lineHeight = 21.sp, color = colors.ink,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                )
                                if (conversation.busy) {
                                    Text("处理中…", color = colors.blue, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = colors.line, thickness = 0.5.dp)
        Button(
            onClick = onNew,
            enabled = state.historyReady && state.loggedIn,
            modifier = Modifier.fillMaxWidth().padding(16.dp).heightIn(min = 52.dp),
            shape = RoundedCornerShape(22.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.ink, contentColor = BgCard)
        ) { Text("＋ 新会话", fontSize = 14.sp) }
    }
}

@Composable
private fun ChatComposer(
    text: String,
    busy: Boolean,
    colors: ChatColors,
    onTextChange: (String) -> Unit,
    onSend: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        shape = RoundedCornerShape(22.dp),
        color = BgCard,
        border = BorderStroke(1.dp, colors.line)
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BasicTextField(
                value = text,
                onValueChange = onTextChange,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                enabled = !busy,
                maxLines = 5,
                textStyle = TextStyle(color = colors.ink, fontSize = 15.sp, lineHeight = 23.sp),
                cursorBrush = SolidColor(colors.blue),
                decorationBox = { innerTextField ->
                    Box(Modifier.padding(vertical = 12.dp), contentAlignment = Alignment.CenterStart) {
                        if (text.isEmpty()) {
                            Text(
                                if (busy) "等待助手回复…" else "输入你想处理的任务…",
                                color = colors.muted, fontSize = 15.sp, lineHeight = 23.sp
                            )
                        }
                        innerTextField()
                    }
                }
            )
            Button(
                onClick = onSend,
                enabled = !busy && text.isNotBlank(),
                modifier = Modifier.heightIn(min = 48.dp),
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.ink,
                    contentColor = BgCard,
                    disabledContainerColor = colors.soft,
                    disabledContentColor = colors.muted
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
            ) { Text("发送", fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun ChatBubble(message: AiChatMessage, colors: ChatColors, onHeightChange: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().onSizeChanged { onHeightChange(it.height) }) {
        val bubbleWidth = if (message.fromUser) maxWidth * 0.88f else maxWidth
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = if (message.fromUser) Alignment.End else Alignment.Start
        ) {
            Surface(
                modifier = Modifier.widthIn(max = bubbleWidth),
                shape = RoundedCornerShape(18.dp),
                color = if (message.fromUser) colors.soft else BgCard,
                border = BorderStroke(1.dp, colors.line)
            ) {
                SelectionContainer {
                    if (message.fromUser) {
                        Text(
                            message.text,
                            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            color = colors.ink, fontSize = 15.sp, lineHeight = 24.sp
                        )
                    } else {
                        ChatMarkdown(
                            text = message.text,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            textColor = colors.ink,
                            secondaryColor = colors.muted,
                            codeBackground = colors.soft
                        )
                    }
                }
            }
            message.deliveryNote?.let {
                Text(it, Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp), color = colors.muted, fontSize = 12.sp, lineHeight = 18.sp)
            }
        }
    }
}
