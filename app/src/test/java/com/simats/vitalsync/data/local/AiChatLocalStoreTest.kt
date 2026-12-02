package com.simats.vitalsync.data.local

import android.content.SharedPreferences
import com.simats.vitalsync.data.model.ai.AiChatSessionDto
import com.simats.vitalsync.ui.ai.ChatMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class AiChatLocalStoreTest {

    @Test
    fun sortSessionsMostRecentFirst_ordersNewestTimestampsFirst() {
        val oldest = AiChatSessionDto(id = 1, title = "Oldest", updatedAt = "2026-12-01 08:00:00")
        val middle = AiChatSessionDto(id = 2, title = "Middle", updatedAt = "2026-12-02 09:30:00")
        val newest = AiChatSessionDto(id = 3, title = "Newest", updatedAt = "2026-12-02T14:45:00Z")

        val sorted = AiChatLocalStore.sortSessionsMostRecentFirst(listOf(oldest, newest, middle))

        assertEquals(listOf(3, 2, 1), sorted.map { it.id })
    }

    @Test
    fun mergeRemoteAndLocalSessions_preservesOfflineSessionsAndRespectsDeletedTombstones() {
        val localOffline = AiChatSessionDto(
            id = -1,
            title = "Offline sleep query",
            messageCount = 2,
            updatedAt = "2026-12-02 12:10:00"
        )
        val localUpdatedServer = AiChatSessionDto(
            id = 10,
            title = "Hydration check",
            messageCount = 4,
            updatedAt = "2026-12-02 12:00:00"
        )
        val remoteDeleted = AiChatSessionDto(
            id = 11,
            title = "Deleted earlier offline",
            messageCount = 2,
            updatedAt = "2026-12-02 11:00:00"
        )
        val remoteNew = AiChatSessionDto(
            id = 12,
            title = "Heart rate advice",
            messageCount = 2,
            updatedAt = "2026-12-02 11:30:00"
        )

        val merged = AiChatLocalStore.mergeRemoteAndLocalSessions(
            remote = listOf(remoteDeleted, remoteNew),
            local = listOf(localOffline, localUpdatedServer),
            deletedIds = setOf(11)
        )

        assertEquals(listOf(-1, 10, 12), merged.map { it.id })
        assertFalse(merged.any { it.id == 11 })
    }

    @Test
    fun saveMigrateAndDeleteSession_persistsAcrossStoreInstances() {
        val sharedPrefs = InMemorySharedPreferences()
        val store1 = AiChatLocalStore(sharedPrefs)
        val localId = AiChatLocalStore.nextLocalSessionId(emptyList())
        assertTrue(localId < 0)

        val userMessages = listOf(
            ChatMessage(id = "u1", sender = "USER", text = "How is my resting heart rate today?", timeText = "10:15 AM"),
            ChatMessage(id = "a1", sender = "AI", text = "Your resting heart rate looks steady.", timeText = "10:15 AM")
        )
        val localSession = AiChatSessionDto(
            id = localId,
            title = AiChatLocalStore.deriveConciseSessionTitle("How is my resting heart rate today?"),
            messageCount = 2,
            lastMessage = userMessages.last().text,
            createdAt = "2026-12-02 10:15:00",
            updatedAt = "2026-12-02 10:15:00"
        )
        store1.saveSessionAndMessages(userId = 42, email = "user@vitalsync.app", session = localSession, messages = userMessages)

        // Simulate app restart with new store instance backed by same SharedPreferences
        val store2 = AiChatLocalStore(sharedPrefs)
        val reloadedSessions = store2.getSessions(userId = 42, email = "user@vitalsync.app")
        assertEquals(1, reloadedSessions.size)
        assertEquals("How is my resting heart rate today?", reloadedSessions.first().title)
        assertEquals(2, store2.getMessages(42, "user@vitalsync.app", localId).size)

        // Migrate offline local ID to server session ID
        val serverSess = localSession.copy(id = 88)
        store2.migrateLocalSessionToRemote(42, "user@vitalsync.app", localId, serverSess, userMessages)
        assertEquals(listOf(88), store2.getSessions(42, "user@vitalsync.app").map { it.id })
        assertTrue(store2.getMessages(42, "user@vitalsync.app", localId).isEmpty())
        assertEquals(2, store2.getMessages(42, "user@vitalsync.app", 88).size)

        // Delete session locally and verify tombstone records deletion
        store2.deleteSession(42, "user@vitalsync.app", 88)
        assertTrue(store2.getSessions(42, "user@vitalsync.app").isEmpty())
        assertTrue(88 in store2.getDeletedSessionIds(42, "user@vitalsync.app"))
    }

    @Test
    fun formatSessionTimestampDisplay_formatsTodayAndYesterdayCleanly() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 2, 15, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val nowMillis = cal.timeInMillis

        val todayLabel = AiChatLocalStore.formatSessionTimestampDisplay("2026-12-02 12:30:00", nowMillis)
        val yesterdayLabel = AiChatLocalStore.formatSessionTimestampDisplay("2026-12-01 09:05:00", nowMillis)

        assertTrue(todayLabel.startsWith("Today,"))
        assertTrue(yesterdayLabel.startsWith("Yesterday,"))
    }

    @Test
    fun filterSessionsByQuery_matchesTitleAndStoredMessageContentsCaseInsensitive() {
        val sharedPrefs = InMemorySharedPreferences()
        val store = AiChatLocalStore(sharedPrefs)

        val s1 = AiChatSessionDto(
            id = 1,
            title = "Morning Hydration",
            lastMessage = "Drink 500 ml of water",
            updatedAt = "2026-12-02 10:00:00"
        )
        val s2 = AiChatSessionDto(
            id = 2,
            title = "Cardio Session",
            lastMessage = "Keep zone 2 pace steady",
            updatedAt = "2026-12-02 11:00:00"
        )
        store.saveSessionAndMessages(
            userId = 7,
            email = null,
            session = s1,
            messages = listOf(
                ChatMessage("m1", "USER", "Should I take electrolytes after running?", "10:00 AM"),
                ChatMessage("m2", "AI", "Drink 500 ml of water", "10:01 AM")
            )
        )
        store.saveSessionAndMessages(
            userId = 7,
            email = null,
            session = s2,
            messages = listOf(
                ChatMessage("m3", "USER", "What heart rate zone for recovery?", "11:00 AM"),
                ChatMessage("m4", "AI", "Keep zone 2 pace steady", "11:01 AM")
            )
        )

        val sessions = store.getSessions(7, null)
        val searchTexts = store.getSessionMessageSearchTexts(7, null, sessions)

        // Matches title ("CARDIO")
        assertEquals(listOf(2), AiChatLocalStore.filterSessionsByQuery(sessions, searchTexts, "CARDIO").map { it.id })
        // Matches full stored message content even though it is not in title or lastMessage ("electrolytes")
        assertEquals(listOf(1), AiChatLocalStore.filterSessionsByQuery(sessions, searchTexts, "electrolytes").map { it.id })
        // No match
        assertTrue(AiChatLocalStore.filterSessionsByQuery(sessions, searchTexts, "nonexistent query").isEmpty())
    }

    @Test
    fun formatChatForShare_formatsConversationMessagesAndHandlesEmpty() {
        assertEquals("", AiChatLocalStore.formatChatForShare("New Chat", emptyList()))

        val formatted = AiChatLocalStore.formatChatForShare(
            sessionTitle = "Sleep Recovery Tips",
            messages = listOf(
                ChatMessage("1", "USER", "How can I improve deep sleep?", "10:00 PM"),
                ChatMessage("2", "AI", "Keep your bedroom cool and avoid screens before bed.", "10:00 PM")
            )
        )

        assertTrue(formatted.contains("Sleep Recovery Tips"))
        assertTrue(formatted.contains("You: How can I improve deep sleep?"))
        assertTrue(formatted.contains("VitalSync AI: Keep your bedroom cool and avoid screens before bed."))
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val data = linkedMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = data.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? = data[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (data[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)
        override fun edit(): SharedPreferences.Editor = EditorImpl()
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        private inner class EditorImpl : SharedPreferences.Editor {
            private val pending = linkedMapOf<String, Any?>()
            private val removals = linkedSetOf<String>()
            private var clearAll = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = values?.toSet()
            }

            override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun remove(key: String?): SharedPreferences.Editor = apply {
                if (key != null) removals.add(key)
            }

            override fun clear(): SharedPreferences.Editor = apply {
                clearAll = true
            }

            override fun commit(): Boolean {
                if (clearAll) data.clear()
                removals.forEach { data.remove(it) }
                pending.forEach { (k, v) ->
                    if (v == null) data.remove(k) else data[k] = v
                }
                return true
            }

            override fun apply() {
                commit()
            }
        }
    }
}
