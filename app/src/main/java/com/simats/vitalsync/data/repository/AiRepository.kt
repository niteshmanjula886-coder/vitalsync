package com.simats.vitalsync.data.repository

import com.simats.vitalsync.data.local.SessionManager
import com.simats.vitalsync.data.model.ai.AiChatListResponse
import com.simats.vitalsync.data.model.ai.AiChatMessageDto
import com.simats.vitalsync.data.model.ai.AiChatRequest
import com.simats.vitalsync.data.model.ai.AiChatResponse
import com.simats.vitalsync.data.model.ai.AiChatSessionDto
import com.simats.vitalsync.data.model.ai.AiCreateSessionRequest
import com.simats.vitalsync.data.model.ai.AiCreateSessionResponse
import com.simats.vitalsync.data.model.ai.AiDailyInsightDto
import com.simats.vitalsync.data.model.ai.AiDailyInsightsResponse
import com.simats.vitalsync.data.model.ai.AiHistoryClearResponse
import com.simats.vitalsync.data.model.ai.AiInsightResponse
import com.simats.vitalsync.data.model.ai.OllamaChatMessageDto
import com.simats.vitalsync.data.model.ai.OllamaChatRequest
import com.simats.vitalsync.data.model.profile.WeeklyReportDto
import com.simats.vitalsync.data.network.ApiConstants
import com.simats.vitalsync.data.network.AiApiService
import com.simats.vitalsync.data.network.RetrofitClient
import com.simats.vitalsync.ui.ai.AiChatAssistantRules
import com.simats.vitalsync.ui.ai.ChatMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AiRepository(
    private val apiService: AiApiService = RetrofitClient.aiApiService,
    private val sessionManager: SessionManager? = null
) {

    fun getCurrentUserId(): Int? {
        val user = sessionManager?.getUser()
        return if (user != null && user.id > 0) user.id else null
    }

    fun getCurrentUserEmail(): String? {
        return sessionManager?.getUser()?.email ?: sessionManager?.getUserEmail()
    }

    suspend fun getSessions(userId: Int? = null, email: String? = null): Resource<List<AiChatSessionDto>> =
        withContext(Dispatchers.IO) {
            try {
                val resolvedUserId = userId ?: getCurrentUserId()
                val resolvedEmail = email ?: getCurrentUserEmail()
                val response = apiService.getSessions(resolvedUserId, resolvedEmail)
                if (response.isSuccessful) {
                    val body = response.body()
                    if (body != null && body.success) {
                        Resource.Success(body.sessions)
                    } else {
                        Resource.Error(body?.message ?: "Failed to retrieve chat sessions")
                    }
                } else {
                    Resource.Error("HTTP Error: ${response.code()}", response.code())
                }
            } catch (e: Exception) {
                Resource.Error(ApiConstants.resolveNetworkErrorMessage(e), throwable = e)
            }
        }

    suspend fun createSession(title: String = "New Chat", userId: Int? = null): Resource<AiCreateSessionResponse> =
        withContext(Dispatchers.IO) {
            try {
                val resolvedUserId = userId ?: getCurrentUserId()
                val request = AiCreateSessionRequest(userId = resolvedUserId, title = title)
                val response = apiService.createSession(request)
                if (response.isSuccessful) {
                    val body = response.body()
                    if (body != null && body.success) {
                        Resource.Success(body)
                    } else {
                        Resource.Error(body?.message ?: "Failed to create new chat session")
                    }
                } else {
                    Resource.Error("HTTP Error: ${response.code()}", response.code())
                }
            } catch (e: Exception) {
                Resource.Error(ApiConstants.resolveNetworkErrorMessage(e), throwable = e)
            }
        }

    suspend fun deleteSession(sessionId: Int, userId: Int? = null, email: String? = null): Resource<Boolean> =
        withContext(Dispatchers.IO) {
            try {
                val resolvedUserId = userId ?: getCurrentUserId()
                val resolvedEmail = email ?: getCurrentUserEmail()
                val response = apiService.deleteSession(sessionId, resolvedUserId, resolvedEmail)
                if (response.isSuccessful) {
                    val body = response.body()
                    if (body != null && body.success) {
                        Resource.Success(true)
                    } else {
                        Resource.Error(body?.message ?: "Failed to delete session")
                    }
                } else {
                    Resource.Error("HTTP Error: ${response.code()}", response.code())
                }
            } catch (e: Exception) {
                Resource.Error(ApiConstants.resolveNetworkErrorMessage(e), throwable = e)
            }
        }

    suspend fun getChatMessages(sessionId: Int? = null, userId: Int? = null, email: String? = null): Resource<AiChatListResponse> =
        withContext(Dispatchers.IO) {
            try {
                val resolvedUserId = userId ?: getCurrentUserId()
                val resolvedEmail = email ?: getCurrentUserEmail()
                val response = apiService.getChatMessages(resolvedUserId, sessionId, resolvedEmail)
                if (response.isSuccessful) {
                    val body = response.body()
                    if (body != null && body.success) {
                        Resource.Success(body)
                    } else {
                        Resource.Error(body?.message ?: "Failed to retrieve conversation history")
                    }
                } else {
                    Resource.Error("HTTP Error: ${response.code()} ${response.message()}", response.code())
                }
            } catch (e: Exception) {
                Resource.Error(ApiConstants.resolveNetworkErrorMessage(e), throwable = e)
            }
        }

    suspend fun sendAiChatMessage(
        userId: Int,
        message: String,
        sessionId: Int? = null,
        email: String? = null,
        conversationHistory: List<ChatMessage> = emptyList(),
        liveContext: String? = null
    ): Resource<AiChatResponse> =
        withContext(Dispatchers.IO) {
            try {
                val resolvedUserId = if (userId > 0) userId else getCurrentUserId()
                val resolvedEmail = email?.takeIf { it.isNotBlank() } ?: getCurrentUserEmail()
                val recentHistoryDtos = conversationHistory
                    .filter {
                        it.text.isNotBlank() &&
                            !it.text.startsWith("Unable to reach VitalSync AI", ignoreCase = true) &&
                            !it.text.equals(AiChatAssistantRules.FALLBACK_CANNOT_ASSIST, ignoreCase = true) &&
                            !it.text.equals("Generation stopped.", ignoreCase = true)
                    }
                    .takeLast(10)
                    .map { msg ->
                        OllamaChatMessageDto(
                            role = if (msg.sender.equals("USER", ignoreCase = true)) "user" else "assistant",
                            content = msg.text.trim()
                        )
                    }
                val request = AiChatRequest(
                    userId = resolvedUserId,
                    sessionId = sessionId,
                    email = resolvedEmail,
                    messageText = message,
                    message = message,
                    conversationHistory = recentHistoryDtos,
                    liveContext = liveContext
                )
                val response = apiService.sendAiChatMessage(request)
                if (response.isSuccessful) {
                    val body = response.body()
                    if (body != null && body.success) {
                        Resource.Success(body)
                    } else {
                        Resource.Error(body?.message ?: "Failed to generate AI response")
                    }
                } else {
                    Resource.Error("HTTP Error: ${response.code()} ${response.message()}", response.code())
                }
            } catch (e: Exception) {
                Resource.Error(ApiConstants.resolveNetworkErrorMessage(e), throwable = e)
            }
        }

    suspend fun sendOllamaChat(
        messages: List<OllamaChatMessageDto>,
        model: String = "qwen2.5:1.5b"
    ): Resource<String> =
        withContext(Dispatchers.IO) {
            try {
                val response = apiService.sendOllamaChat(
                    OllamaChatRequest(
                        model = model,
                        messages = messages,
                        stream = false
                    )
                )
                if (response.isSuccessful) {
                    val body = response.body()
                    val text = body?.message?.content?.takeIf { it.isNotBlank() }
                        ?: body?.response?.takeIf { it.isNotBlank() }
                    if (text != null) {
                        Resource.Success(text)
                    } else {
                        Resource.Error("Empty response from AI engine")
                    }
                } else {
                    Resource.Error("HTTP Error: ${response.code()} ${response.message()}", response.code())
                }
            } catch (e: Exception) {
                Resource.Error(ApiConstants.resolveNetworkErrorMessage(e), throwable = e)
            }
        }

    suspend fun getChatHistory(
        userId: Int? = null,
        email: String? = null,
        sessionId: Int? = null
    ): Resource<List<com.simats.vitalsync.data.model.ai.ChatHistoryMessage>> =
        withContext(Dispatchers.IO) {
            try {
                val resolvedUserId = userId ?: getCurrentUserId() ?: 0
                val resolvedEmail = email?.takeIf { it.isNotBlank() } ?: getCurrentUserEmail()
                val response = apiService.getChatHistory(resolvedUserId, resolvedEmail, sessionId)
                if (response.isSuccessful) {
                    val body = response.body()
                    if (body != null && body.success) {
                        Resource.Success(body.messages)
                    } else {
                        Resource.Error(body?.message ?: "Failed to retrieve chat history")
                    }
                } else {
                    Resource.Error("HTTP Error: ${response.code()}", response.code())
                }
            } catch (e: Exception) {
                Resource.Error(ApiConstants.resolveNetworkErrorMessage(e), throwable = e)
            }
        }

    suspend fun sendChatMessage(message: String, sessionId: Int? = null, userId: Int? = null, email: String? = null): Resource<AiChatResponse> =
        withContext(Dispatchers.IO) {
            val resolvedUserId = userId ?: getCurrentUserId() ?: 0
            sendAiChatMessage(userId = resolvedUserId, message = message, sessionId = sessionId, email = email)
        }

    suspend fun getDailyInsight(userId: Int? = null, refresh: Boolean = false): Resource<AiDailyInsightDto> =
        withContext(Dispatchers.IO) {
            try {
                val resolvedUserId = userId ?: getCurrentUserId()
                val response = apiService.getDailyInsight(resolvedUserId, if (refresh) true else null)
                if (response.isSuccessful) {
                    val body = response.body()
                    val insight = body?.insight
                    if (body != null && body.success && insight != null) {
                        Resource.Success(insight)
                    } else {
                        Resource.Error(body?.message ?: "No daily insight available")
                    }
                } else {
                    Resource.Error("HTTP Error: ${response.code()}", response.code())
                }
            } catch (e: Exception) {
                Resource.Error(ApiConstants.resolveNetworkErrorMessage(e), throwable = e)
            }
        }

    suspend fun getAiInsight(
        userId: Int? = null,
        isBtConnected: Boolean = false,
        hydrationMl: Int? = null,
        sleepText: String? = null,
        sleepScore: Int? = null,
        steps: Int? = null,
        stepGoal: Int? = null,
        targetWaterMl: Int? = null
    ): Resource<AiInsightResponse> =
        withContext(Dispatchers.IO) {
            try {
                val resolvedUserId = userId ?: getCurrentUserId() ?: 1
                val response = apiService.getAiInsight(
                    userId = resolvedUserId,
                    isBtConnected = isBtConnected,
                    hydrationMl = hydrationMl,
                    sleepText = sleepText,
                    sleepScore = sleepScore,
                    steps = steps,
                    stepGoal = stepGoal,
                    targetWaterMl = targetWaterMl
                )
                if (response.isSuccessful) {
                    val body = response.body()
                    if (body != null && body.success) {
                        Resource.Success(body)
                    } else {
                        Resource.Error(body?.message ?: "Failed to retrieve AI health insight")
                    }
                } else {
                    Resource.Error("HTTP Error: ${response.code()}", response.code())
                }
            } catch (e: Exception) {
                Resource.Error(ApiConstants.resolveNetworkErrorMessage(e), throwable = e)
            }
        }

    suspend fun getWeeklyReport(userId: Int? = null, email: String? = null): Resource<WeeklyReportDto> =
        withContext(Dispatchers.IO) {
            try {
                val resolvedUserId = userId ?: getCurrentUserId()
                val resolvedEmail = email ?: getCurrentUserEmail()
                val response = RetrofitClient.profileApiService.getWeeklyHealthReport(
                    userId = resolvedUserId,
                    email = resolvedEmail
                )
                if (response.isSuccessful) {
                    val body = response.body()
                    if (body != null && body.success && body.data != null) {
                        Resource.Success(body.data)
                    } else {
                        Resource.Error(body?.message?.ifBlank { null } ?: "Failed to load weekly trends")
                    }
                } else {
                    Resource.Error("HTTP Error: ${response.code()}", response.code())
                }
            } catch (e: Exception) {
                Resource.Error(ApiConstants.resolveNetworkErrorMessage(e), throwable = e)
            }
        }

    suspend fun clearChatHistory(sessionId: Int? = null, userId: Int? = null, email: String? = null): Resource<Boolean> =
        withContext(Dispatchers.IO) {
            try {
                val resolvedUserId = userId ?: getCurrentUserId()
                val resolvedEmail = email ?: getCurrentUserEmail()
                val response = apiService.clearChatHistory(resolvedUserId, sessionId, resolvedEmail)
                if (response.isSuccessful && response.body()?.success == true) {
                    Resource.Success(true)
                } else {
                    Resource.Error(response.body()?.message ?: "Failed to clear history")
                }
            } catch (e: Exception) {
                Resource.Error(ApiConstants.resolveNetworkErrorMessage(e), throwable = e)
            }
        }
}

