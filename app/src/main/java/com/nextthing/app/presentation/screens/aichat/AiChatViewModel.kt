package com.nextthing.app.presentation.screens.aichat

import androidx.lifecycle.ViewModel
import com.nextthing.app.data.service.AiChatSessionStore
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class AiChatViewModel @Inject constructor(
    private val conversation: AiChatSessionStore
) : ViewModel() {
    val uiState = conversation.state
    fun updateInput(text: String) = conversation.updateInput(text)
    fun send(suggestion: String? = null) = conversation.send(suggestion)
    fun newConversation() = conversation.newConversation()
    fun selectConversation(id: String) = conversation.selectConversation(id)
    fun retryHistory() = conversation.retryHistory()
    fun syncTasks() = conversation.syncTasks()
}
