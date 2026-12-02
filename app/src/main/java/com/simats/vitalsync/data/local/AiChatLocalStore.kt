package com.simats.vitalsync.data.local

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.simats.vitalsync.data.model.ai.AiChatSessionDto
import com.simats.vitalsync.ui.ai.ChatMessage
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Persists VitalSync AI chat sessions and message threads locally per user so conversations
 * survive offline usage and app restarts.
 */
class AiChatLocalStore(
    private val prefs: SharedPreferences,
    private val gson: Gson = Gson()
) {
    constructor(context: Context) : this(
        prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    )

    companion object {
        private const val PREF_NAME = "vitalsync_ai_chat_store"
        private const val KEY_SESSIONS_PREFIX = "sessions_"
        private const val KEY_MESSAGES_PREFIX = "messages_"
        private const val KEY_DELETED_PREFIX = "deleted_"
        private const val MAX_STORED_SESSIONS = 50
        private const val MAX_STORED_MESSAGES_PER_SESSION = 200

        private val TIMESTAMP_PATTERNS = listOf(
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd HH:mm",
            "yyyy-MM-dd"
        )

        fun buildUserStorageKey(userId: Int?, email: String?): String {
            return when {
                userId != null && userId > 0 -> "uid_$userId"
                !email.isNullOrBlank() -> "email_${email.trim().lowercase(Locale.US)}"
                else -> "guest"
            }
        }

        fun nowStorageTimestamp(nowMillis: Long = System.currentTimeMillis()): String {
            val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
            return sdf.format(Date(nowMillis))
        }

        fun parseTimestampMillis(raw: String?): Long {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty()) return 0L
            for (pattern in TIMESTAMP_PATTERNS) {
                try {
                    val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                        isLenient = true
                        if (pattern.endsWith("'Z'")) {
                            timeZone = TimeZone.getTimeZone("UTC")
                        }
                    }
                    val parsed = sdf.parse(text)
                    if (parsed != null) return parsed.time
                } catch (_: Exception) {
                }
            }
            return 0L
        }

        fun sortSessionsMostRecentFirst(sessions: List<AiChatSessionDto>): List<AiChatSessionDto> {
            return sessions.sortedWith(
                compareByDescending<AiChatSessionDto> {
                    maxOf(parseTimestampMillis(it.updatedAt), parseTimestampMillis(it.createdAt))
                }
                    .thenByDescending { it.updatedAt.ifBlank { it.createdAt } }
                    .thenByDescending { it.id }
            )
        }

        fun mergeRemoteAndLocalSessions(
            remote: List<AiChatSessionDto>,
            local: List<AiChatSessionDto>,
            deletedIds: Set<Int> = emptySet()
        ): List<AiChatSessionDto> {
            val byId = linkedMapOf<Int, AiChatSessionDto>()

            local.filter { it.id !in deletedIds }.forEach { sess ->
                byId[sess.id] = sess
            }

            remote.filter { it.id > 0 && it.id !in deletedIds }.forEach { remoteSess ->
                val existingLocal = byId[remoteSess.id]
                if (existingLocal == null) {
                    byId[remoteSess.id] = remoteSess
                } else {
                    val remoteMillis = maxOf(
                        parseTimestampMillis(remoteSess.updatedAt),
                        parseTimestampMillis(remoteSess.createdAt)
                    )
                    val localMillis = maxOf(
                        parseTimestampMillis(existingLocal.updatedAt),
                        parseTimestampMillis(existingLocal.createdAt)
                    )
                    val mergedTitle = remoteSess.title.takeIf {
                        it.isNotBlank() && !it.equals("New Chat", ignoreCase = true)
                    } ?: existingLocal.title
                    val mergedLastMessage = remoteSess.lastMessage.ifBlank { existingLocal.lastMessage }
                    val mergedCount = maxOf(remoteSess.messageCount, existingLocal.messageCount)
                    val preferred = if (localMillis > remoteMillis && existingLocal.messageCount >= remoteSess.messageCount) {
                        existingLocal.copy(
                            title = mergedTitle.ifBlank { existingLocal.title },
                            messageCount = mergedCount,
                            lastMessage = mergedLastMessage
                        )
                    } else {
                        remoteSess.copy(
                            title = mergedTitle.ifBlank { remoteSess.title },
                            messageCount = mergedCount,
                            lastMessage = mergedLastMessage
                        )
                    }
                    byId[remoteSess.id] = preferred
                }
            }

            return sortSessionsMostRecentFirst(byId.values.toList())
        }

        fun deriveConciseSessionTitle(firstPrompt: String, existingTitle: String = ""): String {
            if (existingTitle.isNotBlank() && !existingTitle.equals("New Chat", ignoreCase = true)) {
                return existingTitle.trim()
            }
            val cleaned = firstPrompt
                .replace(Regex("\\s+"), " ")
                .trim()
            if (cleaned.isEmpty()) return "New Chat"
            if (cleaned.length <= 42) return cleaned
            val sliced = cleaned.take(40)
            val lastSpace = sliced.lastIndexOf(' ')
            val prefix = if (lastSpace >= 16) sliced.substring(0, lastSpace) else sliced
            return "$prefix..."
        }

        fun formatSessionTimestampDisplay(
            rawTimestamp: String?,
            nowMillis: Long = System.currentTimeMillis()
        ): String {
            val raw = rawTimestamp?.trim().orEmpty()
            if (raw.isEmpty()) return ""
            val millis = parseTimestampMillis(raw)
            if (millis <= 0L) {
                return raw.replace('T', ' ').take(16)
            }

            val timeFormat = SimpleDateFormat("h:mm a", Locale.getDefault())
            val targetCal = Calendar.getInstance().apply { timeInMillis = millis }
            val todayCal = Calendar.getInstance().apply { timeInMillis = nowMillis }
            val yesterdayCal = Calendar.getInstance().apply {
                timeInMillis = nowMillis
                add(Calendar.DAY_OF_YEAR, -1)
            }

            return when {
                isSameDay(targetCal, todayCal) -> "Today, ${timeFormat.format(Date(millis))}"
                isSameDay(targetCal, yesterdayCal) -> "Yesterday, ${timeFormat.format(Date(millis))}"
                else -> SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(millis))
            }
        }

        private fun isSameDay(a: Calendar, b: Calendar): Boolean {
            return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
                a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
        }

        fun nextLocalSessionId(existing: List<AiChatSessionDto>): Int {
            val minExisting = existing.filter { it.id < 0 }.minOfOrNull { it.id } ?: 0
            return minOf(-1, minExisting - 1)
        }

        fun filterSessionsByQuery(
            sessions: List<AiChatSessionDto>,
            messageTextsBySessionId: Map<Int, String>,
            query: String
        ): List<AiChatSessionDto> {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return sessions
            return sessions.filter { sess ->
                sess.title.contains(trimmed, ignoreCase = true) ||
                    sess.lastMessage.contains(trimmed, ignoreCase = true) ||
                    messageTextsBySessionId[sess.id].orEmpty().contains(trimmed, ignoreCase = true)
            }
        }

        fun formatChatForShare(
            sessionTitle: String,
            messages: List<ChatMessage>
        ): String {
            if (messages.isEmpty()) return ""
            val header = sessionTitle.trim()
                .takeIf { it.isNotEmpty() && !it.equals("New Chat", ignoreCase = true) }
            val formattedBody = messages
                .filter { it.text.isNotBlank() }
                .joinToString("\n\n") { msg ->
                    val speaker = if (msg.sender.equals("USER", ignoreCase = true)) {
                        "You"
                    } else {
                        "VitalSync AI"
                    }
                    "$speaker: ${msg.text.trim()}"
                }
            return if (header != null && formattedBody.isNotEmpty()) {
                "$header\n\n$formattedBody"
            } else {
                formattedBody
            }
        }
    }

    @Synchronized
    fun getSessionMessageSearchTexts(
        userId: Int?,
        email: String?,
        sessions: List<AiChatSessionDto> = getSessions(userId, email)
    ): Map<Int, String> {
        val result = linkedMapOf<Int, String>()
        sessions.forEach { sess ->
            val msgs = getMessages(userId, email, sess.id)
            if (msgs.isNotEmpty()) {
                result[sess.id] = msgs.joinToString("\n") { it.text }
            }
        }
        return result
    }

    @Synchronized
    fun getSessions(userId: Int?, email: String?): List<AiChatSessionDto> {
        val userKey = buildUserStorageKey(userId, email)
        val rawJson = prefs.getString("$KEY_SESSIONS_PREFIX$userKey", null) ?: return emptyList()
        return try {
            val type = object : TypeToken<List<AiChatSessionDto>>() {}.type
            val parsed: List<AiChatSessionDto> = gson.fromJson(rawJson, type) ?: emptyList()
            val deletedIds = getDeletedSessionIds(userId, email)
            sortSessionsMostRecentFirst(parsed.filter { it.id !in deletedIds })
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun saveSessions(userId: Int?, email: String?, sessions: List<AiChatSessionDto>) {
        val userKey = buildUserStorageKey(userId, email)
        val sorted = sortSessionsMostRecentFirst(sessions).take(MAX_STORED_SESSIONS)
        prefs.edit()
            .putString("$KEY_SESSIONS_PREFIX$userKey", gson.toJson(sorted))
            .commit()
    }

    @Synchronized
    fun getMessages(userId: Int?, email: String?, sessionId: Int): List<ChatMessage> {
        val userKey = buildUserStorageKey(userId, email)
        val rawJson = prefs.getString("$KEY_MESSAGES_PREFIX${userKey}_$sessionId", null) ?: return emptyList()
        return try {
            val type = object : TypeToken<List<ChatMessage>>() {}.type
            gson.fromJson(rawJson, type) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun saveSessionAndMessages(
        userId: Int?,
        email: String?,
        session: AiChatSessionDto,
        messages: List<ChatMessage>
    ) {
        val userKey = buildUserStorageKey(userId, email)
        val currentDeleted = getDeletedSessionIds(userId, email).toMutableSet()
        currentDeleted.remove(session.id)

        val currentSessions = getSessionsInternal(userKey).toMutableList()
        val existingIdx = currentSessions.indexOfFirst { it.id == session.id }
        if (existingIdx >= 0) {
            currentSessions[existingIdx] = session
        } else {
            currentSessions.add(0, session)
        }
        val sorted = sortSessionsMostRecentFirst(currentSessions).take(MAX_STORED_SESSIONS)
        val trimmedMsgs = messages.takeLast(MAX_STORED_MESSAGES_PER_SESSION)

        prefs.edit()
            .putString("$KEY_SESSIONS_PREFIX$userKey", gson.toJson(sorted))
            .putString("$KEY_MESSAGES_PREFIX${userKey}_${session.id}", gson.toJson(trimmedMsgs))
            .putStringSet("$KEY_DELETED_PREFIX$userKey", currentDeleted.map { it.toString() }.toSet())
            .commit()
    }

    @Synchronized
    fun migrateLocalSessionToRemote(
        userId: Int?,
        email: String?,
        oldLocalId: Int,
        newRemoteSession: AiChatSessionDto,
        messages: List<ChatMessage>
    ) {
        val userKey = buildUserStorageKey(userId, email)
        val currentSessions = getSessionsInternal(userKey)
            .filterNot { it.id == oldLocalId || it.id == newRemoteSession.id }
            .toMutableList()
        currentSessions.add(0, newRemoteSession)

        val sorted = sortSessionsMostRecentFirst(currentSessions).take(MAX_STORED_SESSIONS)
        val trimmedMsgs = messages.takeLast(MAX_STORED_MESSAGES_PER_SESSION)

        prefs.edit()
            .remove("$KEY_MESSAGES_PREFIX${userKey}_$oldLocalId")
            .putString("$KEY_SESSIONS_PREFIX$userKey", gson.toJson(sorted))
            .putString("$KEY_MESSAGES_PREFIX${userKey}_${newRemoteSession.id}", gson.toJson(trimmedMsgs))
            .commit()
    }

    @Synchronized
    fun deleteSession(userId: Int?, email: String?, sessionId: Int) {
        val userKey = buildUserStorageKey(userId, email)
        val updated = getSessionsInternal(userKey).filterNot { it.id == sessionId }
        val deleted = getDeletedSessionIds(userId, email).toMutableSet()
        if (sessionId > 0) {
            deleted.add(sessionId)
        }

        prefs.edit()
            .remove("$KEY_MESSAGES_PREFIX${userKey}_$sessionId")
            .putString("$KEY_SESSIONS_PREFIX$userKey", gson.toJson(updated))
            .putStringSet("$KEY_DELETED_PREFIX$userKey", deleted.map { it.toString() }.toSet())
            .commit()
    }

    @Synchronized
    fun getDeletedSessionIds(userId: Int?, email: String?): Set<Int> {
        val userKey = buildUserStorageKey(userId, email)
        val rawSet = prefs.getStringSet("$KEY_DELETED_PREFIX$userKey", emptySet()) ?: emptySet()
        return rawSet.mapNotNull { it.toIntOrNull() }.toSet()
    }

    @Synchronized
    fun clearDeletedTombstone(userId: Int?, email: String?, sessionId: Int) {
        val userKey = buildUserStorageKey(userId, email)
        val updated = getDeletedSessionIds(userId, email).filterNot { it == sessionId }
        prefs.edit()
            .putStringSet("$KEY_DELETED_PREFIX$userKey", updated.map { it.toString() }.toSet())
            .commit()
    }

    private fun getSessionsInternal(userKey: String): List<AiChatSessionDto> {
        val rawJson = prefs.getString("$KEY_SESSIONS_PREFIX$userKey", null) ?: return emptyList()
        return try {
            val type = object : TypeToken<List<AiChatSessionDto>>() {}.type
            gson.fromJson(rawJson, type) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }
}
