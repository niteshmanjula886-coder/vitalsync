package com.simats.vitalsync.ui.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class AiChatAssistantRulesTest {

    @Test
    fun isJokeRequest_detectsDirectAndFollowUpPromptsWithoutFalsePositives() {
        assertTrue(AiChatAssistantRules.isJokeRequest("Tell me a joke"))
        assertTrue(AiChatAssistantRules.isJokeRequest("Can you make me laugh?"))
        assertFalse(AiChatAssistantRules.isJokeRequest("another"))

        val historyWithJoke = listOf(
            ChatMessage("1", "USER", "Tell me a joke", "10:00 AM"),
            ChatMessage("2", "AI", AiChatAssistantRules.JOKES.first(), "10:00 AM")
        )
        assertTrue(AiChatAssistantRules.isJokeRequest("another", historyWithJoke))
        assertTrue(AiChatAssistantRules.isJokeRequest("one more!", historyWithJoke))
        assertFalse(AiChatAssistantRules.isJokeRequest("What is my heart rate?", historyWithJoke))
    }

    @Test
    fun pickNextJoke_avoidsRepeatsAcrossSessionAndNeverDuplicatesBackToBack() {
        val history = mutableListOf<ChatMessage>()
        val random = Random(42)
        val pickedInFirstPass = mutableListOf<String>()

        repeat(AiChatAssistantRules.JOKES.size) { idx ->
            history.add(ChatMessage("u$idx", "USER", if (idx == 0) "Tell me a joke" else "another", "10:00 AM"))
            val joke = AiChatAssistantRules.pickNextJoke(history, random)
            if (pickedInFirstPass.isNotEmpty()) {
                assertNotEquals("Back-to-back joke repeated at index $idx", pickedInFirstPass.last(), joke)
            }
            pickedInFirstPass.add(joke)
            history.add(ChatMessage("a$idx", "AI", joke, "10:00 AM"))
        }

        // All jokes in the expanded pool should appear before any repeat
        assertEquals(AiChatAssistantRules.JOKES.size, pickedInFirstPass.toSet().size)

        // Even after exhausting the pool, the next turn must still differ from the immediately preceding joke
        val nextAfterCycle = AiChatAssistantRules.pickNextJoke(history, random)
        assertNotEquals(pickedInFirstPass.last(), nextAfterCycle)
    }

    @Test
    fun normalizeAssistantReply_returnsExactFallbackForUnknownOrErrorAndPreservesRealAnswers() {
        assertEquals(
            AiChatAssistantRules.FALLBACK_CANNOT_ASSIST,
            AiChatAssistantRules.normalizeAssistantReply("")
        )
        assertEquals(
            AiChatAssistantRules.FALLBACK_CANNOT_ASSIST,
            AiChatAssistantRules.normalizeAssistantReply(null)
        )
        assertEquals(
            AiChatAssistantRules.FALLBACK_CANNOT_ASSIST,
            AiChatAssistantRules.normalizeAssistantReply("Unable to reach VitalSync AI: timeout")
        )
        assertEquals(
            AiChatAssistantRules.FALLBACK_CANNOT_ASSIST,
            AiChatAssistantRules.normalizeAssistantReply("I cannot assist with that request.")
        )

        val validHealthAnswer = "Your resting heart rate is 68 bpm (Good). Stay hydrated."
        assertEquals(validHealthAnswer, AiChatAssistantRules.normalizeAssistantReply(validHealthAnswer))
    }
}
