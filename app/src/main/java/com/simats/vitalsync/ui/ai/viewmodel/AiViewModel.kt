package com.simats.vitalsync.ui.ai.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.simats.vitalsync.data.ai.LiveUserContextBuilder
import com.simats.vitalsync.data.local.AiChatLocalStore
import com.simats.vitalsync.data.local.SessionManager
import com.simats.vitalsync.data.model.ai.AiChatSessionDto
import com.simats.vitalsync.data.model.ai.AiDailyInsightDto
import com.simats.vitalsync.data.model.ai.AiInsightResponse
import com.simats.vitalsync.data.model.profile.WeeklyReportDto
import com.simats.vitalsync.data.network.ApiConstants
import com.simats.vitalsync.data.repository.AiRepository
import com.simats.vitalsync.data.repository.Resource
import com.simats.vitalsync.ui.ai.AiChatAssistantRules
import com.simats.vitalsync.ui.ai.ChatMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class AiUiState(
    val messages: List<ChatMessage> = emptyList(),
    val sessions: List<AiChatSessionDto> = emptyList(),
    val sessionSearchTexts: Map<Int, String> = emptyMap(),
    val currentSessionId: Int? = null,
    val currentSessionTitle: String = "New Chat",
    val isLoadingMessages: Boolean = false,
    val isLoadingSessions: Boolean = false,
    val isSending: Boolean = false,
    val isAiThinking: Boolean = false,
    val isGenerating: Boolean = false,
    val dailyInsight: AiDailyInsightDto? = null,
    val aiInsight: AiInsightResponse? = null,
    val isInsightLoading: Boolean = false,
    val weeklyReport: WeeklyReportDto? = null,
    val isWeeklyTrendsLoading: Boolean = false,
    val errorMessage: String? = null,
    val activeModelLabel: String = "VitalSync AI • Active",
    val streamingMessage: ChatMessage? = null
)

class AiViewModel(
    application: Application,
    private val repository: AiRepository = AiRepository(sessionManager = SessionManager.getInstance(application)),
    private val localStore: AiChatLocalStore = AiChatLocalStore(application)
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(AiUiState())
    val uiState: StateFlow<AiUiState> = _uiState.asStateFlow()

    private val _isAiThinking = MutableStateFlow(false)
    val isAiThinking: StateFlow<Boolean> = _isAiThinking.asStateFlow()

    private var generationJob: Job? = null
    private var preferEmptyNewChat: Boolean = false
    private var silentCancelOnSwitch: Boolean = false

    init {
        if (SessionManager.getInstance(application).isLoggedIn()) {
            // Launch optional AI daily insight & weekly trends asynchronously without blocking initial UI render
            loadDailyInsight()
            loadWeeklyTrends()
        }
    }

    private fun resolveIdentity(userId: Int? = null, email: String? = null): Pair<Int?, String?> {
        val resolvedUserId = userId?.takeIf { it > 0 } ?: repository.getCurrentUserId()
        val resolvedEmail = email?.takeIf { it.isNotBlank() } ?: repository.getCurrentUserEmail()
        return resolvedUserId to resolvedEmail
    }

    private fun readLocalSessionsAndSearch(
        userId: Int?,
        email: String?
    ): Pair<List<AiChatSessionDto>, Map<Int, String>> {
        val sessions = localStore.getSessions(userId, email)
        val searchTexts = localStore.getSessionMessageSearchTexts(userId, email, sessions)
        return sessions to searchTexts
    }

    private fun getCurrentTimeText(): String {
        return SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date())
    }

    fun loadChatHistory(userId: Int? = null, email: String? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isLoadingMessages = true, errorMessage = null) }
            try {
                val resolvedUserId = userId ?: repository.getCurrentUserId()
                val resolvedEmail = email?.takeIf { it.isNotBlank() } ?: repository.getCurrentUserEmail()
                when (val result = withTimeout(8_000L) { repository.getChatHistory(userId = resolvedUserId, email = resolvedEmail) }) {
                    is Resource.Success -> {
                        val historyMessages = result.data.map { dto ->
                            val timeStr = formatTimestampToTime(dto.createdAt)
                            ChatMessage(
                                id = dto.id.toString(),
                                sender = if (dto.sender.equals("user", ignoreCase = true)) "USER" else "AI",
                                text = dto.message,
                                timeText = timeStr
                            )
                        }
                        _uiState.update {
                            it.copy(
                                messages = historyMessages,
                                isLoadingMessages = false
                            )
                        }
                    }
                    is Resource.Error -> {
                        _uiState.update {
                            it.copy(
                                isLoadingMessages = false,
                                errorMessage = result.message
                            )
                        }
                    }
                    is Resource.Loading -> {}
                }
            } catch (_: SocketTimeoutException) {
                _uiState.update { it.copy(isLoadingMessages = false, errorMessage = ApiConstants.SERVER_UNREACHABLE_MESSAGE) }
            } catch (_: ConnectException) {
                _uiState.update { it.copy(isLoadingMessages = false, errorMessage = ApiConstants.SERVER_UNREACHABLE_MESSAGE) }
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoadingMessages = false, errorMessage = ApiConstants.resolveNetworkErrorMessage(e)) }
            } finally {
                _uiState.update { it.copy(isLoadingMessages = false) }
            }
        }
    }

    private fun formatTimestampToTime(timestamp: String?): String {
        if (timestamp.isNullOrBlank()) return getCurrentTimeText()
        return try {
            val sdfIn = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
            val d = sdfIn.parse(timestamp)
            if (d != null) {
                SimpleDateFormat("hh:mm a", Locale.getDefault()).format(d)
            } else {
                timestamp
            }
        } catch (_: Exception) {
            timestamp
        }
    }

    fun loadSessions(userId: Int? = null, email: String? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            val (resolvedUserId, resolvedEmail) = resolveIdentity(userId, email)
            val (cachedLocal, cachedSearch) = readLocalSessionsAndSearch(resolvedUserId, resolvedEmail)
            if (cachedLocal.isNotEmpty()) {
                _uiState.update { it.copy(sessions = cachedLocal, sessionSearchTexts = cachedSearch) }
            }
            _uiState.update { it.copy(isLoadingSessions = true) }
            try {
                when (val result = withTimeout(8_000L) { repository.getSessions(userId = resolvedUserId, email = resolvedEmail) }) {
                    is Resource.Success -> {
                        val latestLocal = localStore.getSessions(resolvedUserId, resolvedEmail)
                        val deletedIds = localStore.getDeletedSessionIds(resolvedUserId, resolvedEmail)
                        val merged = AiChatLocalStore.mergeRemoteAndLocalSessions(
                            remote = result.data,
                            local = latestLocal,
                            deletedIds = deletedIds
                        )
                        localStore.saveSessions(resolvedUserId, resolvedEmail, merged)
                        val searchTexts = localStore.getSessionMessageSearchTexts(resolvedUserId, resolvedEmail, merged)
                        _uiState.update {
                            it.copy(
                                sessions = merged,
                                sessionSearchTexts = searchTexts,
                                isLoadingSessions = false
                            )
                        }
                    }
                    is Resource.Error -> {
                        _uiState.update { it.copy(isLoadingSessions = false) }
                    }
                    is Resource.Loading -> {}
                }
            } catch (_: Exception) {
                _uiState.update { it.copy(isLoadingSessions = false) }
            } finally {
                _uiState.update { it.copy(isLoadingSessions = false) }
            }
        }
    }

    fun loadSessionsAndInitialChat(userId: Int? = null, email: String? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            val (resolvedUserId, resolvedEmail) = resolveIdentity(userId, email)
            val (cachedLocalSessions, cachedSearchTexts) = readLocalSessionsAndSearch(resolvedUserId, resolvedEmail)

            if (preferEmptyNewChat) {
                _uiState.update {
                    it.copy(
                        sessions = cachedLocalSessions,
                        sessionSearchTexts = cachedSearchTexts,
                        isLoadingSessions = cachedLocalSessions.isEmpty(),
                        isLoadingMessages = false
                    )
                }
            } else {
                val activeLocal = _uiState.value.currentSessionId?.let { activeId ->
                    cachedLocalSessions.firstOrNull { it.id == activeId }
                } ?: cachedLocalSessions.firstOrNull()
                val cachedMessages = activeLocal?.let {
                    localStore.getMessages(resolvedUserId, resolvedEmail, it.id)
                }.orEmpty()

                _uiState.update {
                    it.copy(
                        sessions = cachedLocalSessions,
                        sessionSearchTexts = cachedSearchTexts,
                        currentSessionId = activeLocal?.id ?: it.currentSessionId,
                        currentSessionTitle = activeLocal?.title ?: it.currentSessionTitle,
                        messages = if (cachedMessages.isNotEmpty()) cachedMessages else it.messages,
                        isLoadingSessions = cachedLocalSessions.isEmpty(),
                        isLoadingMessages = activeLocal != null && cachedMessages.isEmpty()
                    )
                }
            }

            try {
                when (val sessResult = withTimeout(8_000L) { repository.getSessions(userId = resolvedUserId, email = resolvedEmail) }) {
                    is Resource.Success -> {
                        val latestLocal = localStore.getSessions(resolvedUserId, resolvedEmail)
                        val deletedIds = localStore.getDeletedSessionIds(resolvedUserId, resolvedEmail)
                        val sessions = AiChatLocalStore.mergeRemoteAndLocalSessions(
                            remote = sessResult.data,
                            local = latestLocal,
                            deletedIds = deletedIds
                        )
                        localStore.saveSessions(resolvedUserId, resolvedEmail, sessions)
                        val searchTexts = localStore.getSessionMessageSearchTexts(resolvedUserId, resolvedEmail, sessions)

                        if (preferEmptyNewChat) {
                            _uiState.update {
                                it.copy(
                                    sessions = sessions,
                                    sessionSearchTexts = searchTexts,
                                    isLoadingSessions = false,
                                    isLoadingMessages = false
                                )
                            }
                            return@launch
                        }

                        val activeId = _uiState.value.currentSessionId?.takeIf { id -> sessions.any { it.id == id } }
                        val targetSession = if (activeId != null) {
                            sessions.firstOrNull { it.id == activeId }
                        } else {
                            sessions.firstOrNull()
                        }
                        val targetSessionId = targetSession?.id
                        val targetTitle = targetSession?.title ?: "New Chat"

                        _uiState.update {
                            it.copy(
                                sessions = sessions,
                                sessionSearchTexts = searchTexts,
                                currentSessionId = targetSessionId,
                                currentSessionTitle = targetTitle,
                                isLoadingSessions = false
                            )
                        }

                        if (targetSessionId != null) {
                            loadChatMessages(targetSessionId, userId = resolvedUserId, email = resolvedEmail)
                        } else {
                            _uiState.update { it.copy(isLoadingMessages = false) }
                        }
                    }
                    is Resource.Error -> {
                        _uiState.update { it.copy(isLoadingSessions = false, isLoadingMessages = false) }
                    }
                    is Resource.Loading -> {}
                }
            } catch (_: Exception) {
                _uiState.update { it.copy(isLoadingSessions = false, isLoadingMessages = false) }
            } finally {
                _uiState.update { it.copy(isLoadingSessions = false, isLoadingMessages = false) }
            }
        }
    }

    fun loadChatMessages(
        sessionId: Int? = _uiState.value.currentSessionId,
        userId: Int? = null,
        email: String? = null
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val (resolvedUserId, resolvedEmail) = resolveIdentity(userId, email)
            val cachedMessages = if (sessionId != null) {
                localStore.getMessages(resolvedUserId, resolvedEmail, sessionId)
            } else {
                emptyList()
            }
            if (cachedMessages.isNotEmpty()) {
                _uiState.update {
                    it.copy(
                        messages = cachedMessages,
                        isLoadingMessages = false,
                        errorMessage = null
                    )
                }
            } else {
                _uiState.update { it.copy(isLoadingMessages = true, errorMessage = null) }
            }

            if (sessionId == null || sessionId < 0) {
                _uiState.update { it.copy(isLoadingMessages = false) }
                return@launch
            }

            try {
                when (val result = withTimeout(8_000L) { repository.getChatMessages(sessionId = sessionId, userId = resolvedUserId, email = resolvedEmail) }) {
                    is Resource.Success -> {
                        val resp = result.data
                        val dtoList = resp.messages
                        val domainMessages = dtoList.map { dto ->
                            ChatMessage(
                                id = dto.id.ifEmpty { UUID.randomUUID().toString() },
                                sender = dto.sender.uppercase(),
                                text = dto.text,
                                timeText = dto.timeText.ifEmpty { getCurrentTimeText() }
                            )
                        }
                        val effectiveMessages = if (domainMessages.isNotEmpty()) domainMessages else cachedMessages
                        val resolvedTitle = resp.sessionTitle?.takeIf { it.isNotBlank() } ?: _uiState.value.currentSessionTitle
                        val effectiveSessionId = resp.sessionId ?: sessionId
                        if (effectiveMessages.isNotEmpty()) {
                            val existingSess = localStore.getSessions(resolvedUserId, resolvedEmail)
                                .firstOrNull { it.id == effectiveSessionId }
                            val updatedSess = (existingSess ?: AiChatSessionDto(
                                id = effectiveSessionId,
                                title = resolvedTitle,
                                createdAt = AiChatLocalStore.nowStorageTimestamp(),
                                updatedAt = AiChatLocalStore.nowStorageTimestamp()
                            )).copy(
                                title = resolvedTitle.ifBlank { existingSess?.title ?: "New Chat" },
                                messageCount = maxOf(existingSess?.messageCount ?: 0, effectiveMessages.size),
                                lastMessage = effectiveMessages.lastOrNull()?.text.orEmpty()
                            )
                            localStore.saveSessionAndMessages(resolvedUserId, resolvedEmail, updatedSess, effectiveMessages)
                        }
                        val (updatedSessions, updatedSearchTexts) = readLocalSessionsAndSearch(resolvedUserId, resolvedEmail)
                        _uiState.update {
                            it.copy(
                                messages = effectiveMessages,
                                currentSessionId = effectiveSessionId,
                                currentSessionTitle = resolvedTitle,
                                sessions = updatedSessions.ifEmpty { it.sessions },
                                sessionSearchTexts = if (updatedSearchTexts.isNotEmpty()) updatedSearchTexts else it.sessionSearchTexts,
                                isLoadingMessages = false
                            )
                        }
                    }
                    is Resource.Error -> {
                        _uiState.update {
                            it.copy(
                                isLoadingMessages = false,
                                errorMessage = if (cachedMessages.isEmpty()) result.message else null
                            )
                        }
                    }
                    is Resource.Loading -> {}
                }
            } catch (_: Exception) {
                _uiState.update { it.copy(isLoadingMessages = false) }
            } finally {
                _uiState.update { it.copy(isLoadingMessages = false) }
            }
        }
    }

    fun selectSession(session: AiChatSessionDto, userId: Int? = null, email: String? = null) {
        preferEmptyNewChat = false
        if (generationJob?.isActive == true) {
            silentCancelOnSwitch = true
            generationJob?.cancel()
            generationJob = null
            _isAiThinking.value = false
        }
        if (_uiState.value.currentSessionId == session.id && _uiState.value.messages.isNotEmpty()) {
            return
        }
        val (resolvedUserId, resolvedEmail) = resolveIdentity(userId, email)
        val cachedMessages = localStore.getMessages(resolvedUserId, resolvedEmail, session.id)
        _uiState.update {
            it.copy(
                currentSessionId = session.id,
                currentSessionTitle = session.title.ifBlank { "New Chat" },
                messages = cachedMessages,
                isSending = false,
                isAiThinking = false,
                isGenerating = false,
                streamingMessage = null,
                errorMessage = null
            )
        }
        loadChatMessages(session.id, userId = resolvedUserId, email = resolvedEmail)
    }

    fun startNewChat() {
        preferEmptyNewChat = true
        if (generationJob?.isActive == true) {
            silentCancelOnSwitch = true
            generationJob?.cancel()
            generationJob = null
            _isAiThinking.value = false
        }
        _uiState.update {
            it.copy(
                currentSessionId = null,
                currentSessionTitle = "New Chat",
                messages = emptyList(),
                isSending = false,
                isAiThinking = false,
                isGenerating = false,
                isLoadingMessages = false,
                streamingMessage = null,
                errorMessage = null
            )
        }
    }

    fun deleteSession(sessionId: Int, userId: Int? = null, email: String? = null) {
        val (resolvedUserId, resolvedEmail) = resolveIdentity(userId, email)
        val wasActive = (_uiState.value.currentSessionId == sessionId)
        localStore.deleteSession(resolvedUserId, resolvedEmail, sessionId)
        val (updatedLocal, updatedSearch) = readLocalSessionsAndSearch(resolvedUserId, resolvedEmail)
        _uiState.update { it.copy(sessions = updatedLocal, sessionSearchTexts = updatedSearch) }
        if (wasActive) {
            startNewChat()
        }

        if (sessionId <= 0) return

        viewModelScope.launch(Dispatchers.IO) {
            when (repository.deleteSession(sessionId, userId = resolvedUserId, email = resolvedEmail)) {
                is Resource.Success -> {
                    localStore.clearDeletedTombstone(resolvedUserId, resolvedEmail, sessionId)
                    loadSessions(userId = resolvedUserId, email = resolvedEmail)
                }
                is Resource.Error -> {
                    // Keep local tombstone so deleted item stays removed offline
                }
                is Resource.Loading -> {}
            }
        }
    }

    fun sendMessage(userId: Int, prompt: String, email: String? = null) {
        val trimmed = prompt.trim()
        if (trimmed.isEmpty()) return

        preferEmptyNewChat = false
        silentCancelOnSwitch = false
        val userMsgId = UUID.randomUUID().toString()
        val timeNow = getCurrentTimeText()
        val (resolvedUserId, resolvedEmail) = resolveIdentity(userId, email)
        val currentState = _uiState.value
        val activeSessionId = currentState.currentSessionId
        val effectiveLocalSessionId = activeSessionId ?: AiChatLocalStore.nextLocalSessionId(currentState.sessions)
        val remoteSessionId = activeSessionId?.takeIf { it > 0 }
        val priorMessages = currentState.messages
        val liveContextSnapshot = LiveUserContextBuilder.buildLiveContextSnapshot(
            context = getApplication(),
            weeklyReport = currentState.weeklyReport,
            aiInsight = currentState.aiInsight
        )

        val existingSession = currentState.sessions.firstOrNull { it.id == effectiveLocalSessionId }
        val derivedTitle = AiChatLocalStore.deriveConciseSessionTitle(
            firstPrompt = trimmed,
            existingTitle = existingSession?.title ?: currentState.currentSessionTitle
        )
        val nowIso = AiChatLocalStore.nowStorageTimestamp()

        val optimisticUserMsg = ChatMessage(
            id = userMsgId,
            sender = "USER",
            text = trimmed,
            timeText = timeNow
        )
        val updatedMessagesWithUser = priorMessages + optimisticUserMsg
        val optimisticSession = AiChatSessionDto(
            id = effectiveLocalSessionId,
            title = derivedTitle,
            messageCount = updatedMessagesWithUser.size,
            lastMessage = trimmed,
            createdAt = existingSession?.createdAt?.ifBlank { nowIso } ?: nowIso,
            updatedAt = nowIso
        )
        localStore.saveSessionAndMessages(
            userId = resolvedUserId,
            email = resolvedEmail,
            session = optimisticSession,
            messages = updatedMessagesWithUser
        )

        // Optimistically append user message to UI immediately and persist offline right away
        _isAiThinking.value = true
        val (initialSessions, initialSearch) = readLocalSessionsAndSearch(resolvedUserId, resolvedEmail)
        _uiState.update {
            it.copy(
                messages = updatedMessagesWithUser,
                sessions = initialSessions,
                sessionSearchTexts = initialSearch,
                currentSessionId = effectiveLocalSessionId,
                currentSessionTitle = derivedTitle,
                isSending = true,
                isAiThinking = true,
                isGenerating = true,
                errorMessage = null
            )
        }

        fun persistConversationSnapshot(targetSessionId: Int, targetTitle: String, msgs: List<ChatMessage>) {
            val timestampNow = AiChatLocalStore.nowStorageTimestamp()
            val updatedSess = optimisticSession.copy(
                id = targetSessionId,
                title = targetTitle.ifBlank { derivedTitle },
                messageCount = msgs.size,
                lastMessage = msgs.lastOrNull()?.text ?: trimmed,
                updatedAt = timestampNow
            )
            if (effectiveLocalSessionId < 0 && targetSessionId > 0) {
                localStore.migrateLocalSessionToRemote(
                    userId = resolvedUserId,
                    email = resolvedEmail,
                    oldLocalId = effectiveLocalSessionId,
                    newRemoteSession = updatedSess,
                    messages = msgs
                )
            } else {
                localStore.saveSessionAndMessages(
                    userId = resolvedUserId,
                    email = resolvedEmail,
                    session = updatedSess,
                    messages = msgs
                )
            }
        }

        if (AiChatAssistantRules.isJokeRequest(trimmed, priorMessages)) {
            val jokeText = AiChatAssistantRules.pickNextJoke(priorMessages)
            val jokeMsg = ChatMessage(
                id = UUID.randomUUID().toString(),
                sender = "AI",
                text = jokeText,
                timeText = getCurrentTimeText()
            )
            val finalJokeMessages = updatedMessagesWithUser + jokeMsg
            persistConversationSnapshot(effectiveLocalSessionId, derivedTitle, finalJokeMessages)
            val (jokeSessions, jokeSearch) = readLocalSessionsAndSearch(resolvedUserId, resolvedEmail)
            _isAiThinking.value = false
            _uiState.update {
                it.copy(
                    messages = if (it.currentSessionId == effectiveLocalSessionId) finalJokeMessages else it.messages,
                    sessions = jokeSessions,
                    sessionSearchTexts = jokeSearch,
                    isSending = false,
                    isAiThinking = false,
                    isGenerating = false,
                    errorMessage = null
                )
            }
            return
        }

        fun appendFallbackReply(rawError: String?) {
            val fallbackMsg = ChatMessage(
                id = UUID.randomUUID().toString(),
                sender = "AI",
                text = AiChatAssistantRules.FALLBACK_CANNOT_ASSIST,
                timeText = getCurrentTimeText()
            )
            val msgsWithFallback = updatedMessagesWithUser + fallbackMsg
            persistConversationSnapshot(effectiveLocalSessionId, derivedTitle, msgsWithFallback)
            val (errSessions, errSearch) = readLocalSessionsAndSearch(resolvedUserId, resolvedEmail)
            _uiState.update {
                it.copy(
                    messages = if (it.currentSessionId == effectiveLocalSessionId) msgsWithFallback else it.messages,
                    sessions = errSessions,
                    sessionSearchTexts = errSearch,
                    errorMessage = rawError
                )
            }
        }

        generationJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                when (val result = withTimeout(180_000L) {
                    repository.sendAiChatMessage(
                        userId = resolvedUserId ?: 0,
                        message = trimmed,
                        sessionId = remoteSessionId,
                        email = resolvedEmail,
                        conversationHistory = priorMessages,
                        liveContext = liveContextSnapshot
                    )
                }) {
                    is Resource.Success -> {
                        val rawReply = result.data.reply?.takeIf { it.isNotBlank() }
                            ?: result.data.message?.takeIf { it.isNotBlank() }
                            ?: result.data.aiResponse?.text?.takeIf { it.isNotBlank() }
                        val replyText = AiChatAssistantRules.normalizeAssistantReply(
                            rawReply?.let { sanitizeAiReply(it) }
                        )

                        val returnedSessionId = result.data.sessionId
                            ?: result.data.aiResponse?.sessionId
                            ?: effectiveLocalSessionId
                        val returnedSessionTitle = result.data.sessionTitle?.takeIf {
                            it.isNotBlank() && !it.equals("New Chat", ignoreCase = true)
                        } ?: derivedTitle

                        val aiMsg = ChatMessage(
                            id = result.data.aiResponse?.id?.ifBlank { null } ?: UUID.randomUUID().toString(),
                            sender = "AI",
                            text = replyText,
                            timeText = result.data.aiResponse?.timeText?.ifBlank { null } ?: getCurrentTimeText()
                        )
                        val revealSnapshots = buildProgressiveRevealSnapshots(replyText)
                        val shouldStreamReveal = revealSnapshots.size > 1 &&
                            !replyText.equals(AiChatAssistantRules.FALLBACK_CANNOT_ASSIST, ignoreCase = true)

                        if (shouldStreamReveal) {
                            _isAiThinking.value = false
                            for (snapshot in revealSnapshots) {
                                val stillSameThread = _uiState.value.currentSessionId == effectiveLocalSessionId ||
                                    _uiState.value.currentSessionId == returnedSessionId
                                if (!stillSameThread || silentCancelOnSwitch) break
                                _uiState.update {
                                    it.copy(
                                        isSending = false,
                                        isAiThinking = false,
                                        isGenerating = true,
                                        currentSessionId = returnedSessionId,
                                        currentSessionTitle = returnedSessionTitle,
                                        streamingMessage = aiMsg.copy(text = snapshot)
                                    )
                                }
                                delay(52L)
                            }
                        }

                        val finalMessages = updatedMessagesWithUser + aiMsg
                        persistConversationSnapshot(returnedSessionId, returnedSessionTitle, finalMessages)
                        val (finalSessions, finalSearch) = readLocalSessionsAndSearch(resolvedUserId, resolvedEmail)

                        _uiState.update {
                            val isViewingSameThread = it.currentSessionId == effectiveLocalSessionId || it.currentSessionId == returnedSessionId
                            it.copy(
                                messages = if (isViewingSameThread) finalMessages else it.messages,
                                sessions = finalSessions,
                                sessionSearchTexts = finalSearch,
                                currentSessionId = if (isViewingSameThread) returnedSessionId else it.currentSessionId,
                                currentSessionTitle = if (isViewingSameThread) returnedSessionTitle else it.currentSessionTitle,
                                streamingMessage = null,
                                activeModelLabel = "VitalSync AI • Active"
                            )
                        }

                        // Refresh sessions list so drawer shows merged server + local history cleanly
                        loadSessions(userId = resolvedUserId, email = resolvedEmail)
                    }
                    is Resource.Error -> {
                        appendFallbackReply(result.message)
                    }
                    is Resource.Loading -> {}
                }
            } catch (ce: CancellationException) {
                if (!silentCancelOnSwitch) {
                    val activePartial = _uiState.value.streamingMessage?.takeIf { it.text.isNotBlank() }
                    val committedStopMsg = activePartial ?: ChatMessage(
                        id = UUID.randomUUID().toString(),
                        sender = "AI",
                        text = "Generation stopped.",
                        timeText = getCurrentTimeText()
                    )
                    val msgsWithStop = updatedMessagesWithUser + committedStopMsg
                    persistConversationSnapshot(effectiveLocalSessionId, derivedTitle, msgsWithStop)
                    val (stopSessions, stopSearch) = readLocalSessionsAndSearch(resolvedUserId, resolvedEmail)
                    _uiState.update {
                        it.copy(
                            messages = if (it.currentSessionId == effectiveLocalSessionId) msgsWithStop else it.messages,
                            sessions = stopSessions,
                            sessionSearchTexts = stopSearch,
                            streamingMessage = null,
                            errorMessage = null
                        )
                    }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(streamingMessage = null) }
                appendFallbackReply(ApiConstants.resolveNetworkErrorMessage(e))
            } finally {
                _isAiThinking.value = false
                generationJob = null
                _uiState.update {
                    it.copy(
                        isSending = false,
                        isAiThinking = false,
                        isGenerating = false,
                        streamingMessage = null
                    )
                }
            }
        }
    }

    fun stopGeneration() {
        silentCancelOnSwitch = false
        generationJob?.cancel()
        generationJob = null
        _isAiThinking.value = false
        _uiState.update {
            it.copy(
                isSending = false,
                isAiThinking = false,
                isGenerating = false
            )
        }
    }

    fun editMessageAndResend(
        targetMessageIndex: Int,
        newText: String,
        explicitUserId: Int? = null,
        explicitEmail: String? = null
    ) {
        val currentMessages = _uiState.value.messages
        if (targetMessageIndex in currentMessages.indices) {
            val truncatedList = currentMessages.take(targetMessageIndex)
            _uiState.update { it.copy(messages = truncatedList) }
        }
        val resolvedUserId = explicitUserId?.takeIf { it > 0 } ?: repository.getCurrentUserId() ?: 0
        sendMessage(userId = resolvedUserId, prompt = newText, email = explicitEmail)
    }

    fun sendMessage(messageText: String, explicitUserId: Int? = null, explicitEmail: String? = null) {
        val resolvedUserId = explicitUserId?.takeIf { it > 0 } ?: repository.getCurrentUserId() ?: 0
        sendMessage(userId = resolvedUserId, prompt = messageText, email = explicitEmail)
    }

    fun loadDailyInsight(userId: Int? = null, forceRefresh: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isInsightLoading = true) }
            try {
                when (val result = withTimeout(6_000L) { repository.getDailyInsight(userId = userId, refresh = forceRefresh) }) {
                    is Resource.Success -> {
                        _uiState.update {
                            it.copy(
                                dailyInsight = result.data,
                                isInsightLoading = false
                            )
                        }
                    }
                    is Resource.Error -> {
                        _uiState.update { it.copy(isInsightLoading = false) }
                    }
                    is Resource.Loading -> {}
                }
            } catch (_: Exception) {
                _uiState.update { it.copy(isInsightLoading = false) }
            } finally {
                _uiState.update { it.copy(isInsightLoading = false) }
            }
        }
    }

    /**
     * Fetch aggregated 7-day telemetry for "Your weekly trends" on the AI screen.
     */
    fun loadWeeklyTrends(userId: Int? = null, email: String? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isWeeklyTrendsLoading = true) }
            try {
                when (val result = withTimeout(6_000L) { repository.getWeeklyReport(userId = userId, email = email) }) {
                    is Resource.Success -> {
                        _uiState.update {
                            it.copy(
                                weeklyReport = result.data,
                                isWeeklyTrendsLoading = false
                            )
                        }
                    }
                    is Resource.Error -> {
                        _uiState.update { it.copy(isWeeklyTrendsLoading = false) }
                    }
                    is Resource.Loading -> {}
                }
            } catch (_: Exception) {
                _uiState.update { it.copy(isWeeklyTrendsLoading = false) }
            } finally {
                _uiState.update { it.copy(isWeeklyTrendsLoading = false) }
            }
        }
    }

    fun fetchDynamicAiInsight(
        userId: Int? = null,
        isBtConnected: Boolean = false,
        hydrationMl: Int? = null,
        sleepText: String? = null,
        sleepScore: Int? = null,
        steps: Int? = null,
        stepGoal: Int? = null,
        targetWaterMl: Int? = null
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isInsightLoading = true) }
            try {
                when (val result = withTimeout(6_000L) {
                    repository.getAiInsight(
                        userId = userId,
                        isBtConnected = isBtConnected,
                        hydrationMl = hydrationMl,
                        sleepText = sleepText,
                        sleepScore = sleepScore,
                        steps = steps,
                        stepGoal = stepGoal,
                        targetWaterMl = targetWaterMl
                    )
                }) {
                    is Resource.Success -> {
                        val insightResp = result.data
                        _uiState.update {
                            it.copy(
                                aiInsight = insightResp,
                                isInsightLoading = false
                            )
                        }
                    }
                    is Resource.Error -> {
                        _uiState.update { it.copy(isInsightLoading = false) }
                    }
                    is Resource.Loading -> {}
                }
            } catch (_: Exception) {
                _uiState.update { it.copy(isInsightLoading = false) }
            } finally {
                _uiState.update { it.copy(isInsightLoading = false) }
            }
        }
    }

    fun clearChatHistory(userId: Int? = null, email: String? = null) {
        val (resolvedUserId, resolvedEmail) = resolveIdentity(userId, email)
        val currSessionId = _uiState.value.currentSessionId
        if (currSessionId != null) {
            deleteSession(currSessionId, userId = resolvedUserId, email = resolvedEmail)
        } else {
            startNewChat()
            viewModelScope.launch(Dispatchers.IO) {
                repository.clearChatHistory(userId = resolvedUserId, email = resolvedEmail)
                loadSessions(userId = resolvedUserId, email = resolvedEmail)
            }
        }
    }

    private fun buildProgressiveRevealSnapshots(fullText: String): List<String> {
        val trimmed = fullText.trim()
        if (trimmed.length <= 45) return listOf(trimmed)

        val chunks = mutableListOf<String>()
        val lines = trimmed.split('\n')
        val builder = StringBuilder()

        for ((idx, line) in lines.withIndex()) {
            if (idx > 0) builder.append('\n')
            val cleanLine = line.trimEnd()
            if (cleanLine.isEmpty()) continue

            if (cleanLine.length <= 95 || cleanLine.contains("**")) {
                builder.append(cleanLine)
                chunks.add(builder.toString())
            } else {
                val words = cleanLine.split(Regex("\\s+"))
                var countInStep = 0
                for ((wIdx, w) in words.withIndex()) {
                    if (wIdx > 0) builder.append(' ')
                    builder.append(w)
                    countInStep++
                    if (countInStep >= 6 || wIdx == words.lastIndex) {
                        chunks.add(builder.toString())
                        countInStep = 0
                    }
                }
            }
        }

        if (chunks.isEmpty()) return listOf(trimmed)
        if (chunks.last() != trimmed) chunks.add(trimmed)

        // Cap total ticks so very long replies stay crisp and never feel sluggish
        val maxTicks = 28
        if (chunks.size <= maxTicks) return chunks
        val stride = (chunks.size + maxTicks - 1) / maxTicks
        val thinned = chunks.filterIndexed { i, _ -> i % stride == 0 }.toMutableList()
        if (thinned.lastOrNull() != trimmed) thinned.add(trimmed)
        return thinned
    }

    private fun sanitizeAiReply(raw: String): String {
        return raw
            .replace(Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\[(LIVE_USER_SNAPSHOT|END_TELEMETRY|NUTRITION REFERENCE BASELINES|MACRO CALCULATION RULES)\\]", RegexOption.IGNORE_CASE), "")
            .replace(Regex("(?i)\\b(qwen2\\.5(:1\\.5b)?|qwen3(:4b)?|ollama)\\b"), "VitalSync AI")
            .trim()
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun resetState() {
        preferEmptyNewChat = false
        silentCancelOnSwitch = true
        generationJob?.cancel()
        generationJob = null
        _uiState.value = AiUiState()
        _isAiThinking.value = false
    }
}

class AiViewModelFactory(private val application: Application) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(AiViewModel::class.java)) {
            return AiViewModel(application) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}

