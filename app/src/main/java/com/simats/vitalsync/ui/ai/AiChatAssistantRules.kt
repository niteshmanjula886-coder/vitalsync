package com.simats.vitalsync.ui.ai

import kotlin.random.Random

/**
 * Local AI chat rules for VitalSync AI:
 * 1. Varied non-repeating joke generator across turns in the active session.
 * 2. Standardized fallback reply ("Sorry I can't assist with you") for unanswerable/unknown queries.
 */
object AiChatAssistantRules {

    const val FALLBACK_CANNOT_ASSIST = "Sorry I can't assist with you"

    val JOKES: List<String> = listOf(
        "Why did the treadmill break up with the elliptical? It felt like they were just going in circles.",
        "I told my step counter I was going on a marathon. It laughed and reminded me the fridge is only twelve steps away.",
        "Why don't skeletons ever lift heavy weights at the gym? Because they don't have the guts.",
        "My doctor told me to watch my drinking, so now I hydrate in front of a mirror.",
        "Why did the cucumber feel calm during a high-intensity workout? Because it was always cool as a cucumber.",
        "What did the left lung say to the right lung after a sprint? We make a breathtaking team.",
        "Why are bananas always great running partners? Because they never slip up on potassium.",
        "I tried to schedule eight hours of sleep last night, but my brain decided to host a midnight documentary marathon instead.",
        "Why did the protein shake apply for a promotion? It wanted to get a little more shredded at work.",
        "Why did the pillow win an award? Because it was always outstanding in its sleep.",
        "My heart rate monitor thinks I just ran a 5K. Really I only dropped my phone on my chest.",
        "Why did the broccoli look so confident at the salad bar? Because it knew it was a natural tree-athlete.",
        "What kind of exercise do lazy programmers prefer? Running away from production bugs.",
        "Why did the dumbbells get invited to every party? Because they always lift the mood.",
        "Why was the smartphone exhausted every evening? Because it spent all day counting someone else's steps.",
        "What do you call a bear doing stretching exercises? A gummy bear.",
        "Why did the coffee cup join a yoga class? It wanted to unwind without losing its buzz.",
        "Why did the bicycle take a nap before the ride? Because it was two-tired.",
        "What did one sneaker say to the other before a morning walk? Together we can go the extra mile.",
        "Why don't clouds ever get sore after a workout? Because they always float through their cool-down.",
        "I asked my smartwatch for motivation to exercise. It blinked 'Low Battery' and same, honestly.",
        "Why did the oatmeal get a standing ovation at breakfast? Because it was well-rolled and full of fiber."
    )

    private val DIRECT_JOKE_REGEX = Regex(
        """\b(jokes?|humor|humour|funny|laugh|pun|puns|meme)\b""",
        RegexOption.IGNORE_CASE
    )

    private val JOKE_FOLLOWUP_REGEX = Regex(
        """^(another(\s+one)?|one\s+more|more|next(\s+one)?|again|tell\s+me\s+another(\s+one)?|give\s+me\s+another(\s+one)?|do\s+another|encore)[!?.]*$""",
        RegexOption.IGNORE_CASE
    )

    fun isJokeRequest(prompt: String, priorMessages: List<ChatMessage> = emptyList()): Boolean {
        val trimmed = prompt.trim()
        if (trimmed.isEmpty()) return false
        if (DIRECT_JOKE_REGEX.containsMatchIn(trimmed)) {
            return true
        }
        if (JOKE_FOLLOWUP_REGEX.matches(trimmed)) {
            val recentTurnHadJoke = priorMessages.takeLast(4).any { msg ->
                val text = msg.text.trim()
                if (msg.sender.equals("USER", ignoreCase = true)) {
                    DIRECT_JOKE_REGEX.containsMatchIn(text)
                } else {
                    text in JOKES
                }
            }
            if (recentTurnHadJoke) return true
        }
        return false
    }

    fun pickNextJoke(
        priorMessages: List<ChatMessage>,
        random: Random = Random.Default
    ): String {
        val lastAiText = priorMessages
            .lastOrNull { !it.sender.equals("USER", ignoreCase = true) }
            ?.text
            ?.trim()

        val usedJokesInSession = priorMessages
            .filter { !it.sender.equals("USER", ignoreCase = true) }
            .map { it.text.trim() }
            .toSet()

        val unusedCandidates = JOKES.filter { it !in usedJokesInSession && it != lastAiText }
        val pool = if (unusedCandidates.isNotEmpty()) {
            unusedCandidates
        } else {
            JOKES.filter { it != lastAiText }.ifEmpty { JOKES }
        }
        return pool[random.nextInt(pool.size)]
    }

    fun isUnanswerableOrGenericFallback(rawReply: String?): Boolean {
        val trimmed = rawReply?.trim().orEmpty()
        if (trimmed.isEmpty()) return true

        val lower = trimmed.lowercase()
        val exactOrErrorMarkers = listOf(
            "sorry i can't assist with you",
            "unable to reach vitalsync ai",
            "vitalsync ai engine returned an empty",
            "vitalsync backend encountered"
        )
        if (exactOrErrorMarkers.any { lower.contains(it) }) {
            return true
        }

        // Only treat generic refusal phrases as unanswerable when the reply itself is a short refusal
        // rather than a detailed multi-line/bulleted health answer with a brief caveat.
        val isSubstantiveResponse = trimmed.length > 180 || trimmed.contains('\n') || trimmed.contains('•')
        if (isSubstantiveResponse) {
            return false
        }

        val shortRefusalMarkers = listOf(
            "i cannot answer that",
            "i can't help with that",
            "i am unable to assist",
            "i cannot assist with that",
            "i don't have the ability",
            "outside my capabilities",
            "as an ai, i cannot",
            "as an ai language model"
        )
        return shortRefusalMarkers.any { lower.contains(it) }
    }

    fun normalizeAssistantReply(rawReply: String?): String {
        val trimmed = rawReply?.trim().orEmpty()
        if (isUnanswerableOrGenericFallback(trimmed)) {
            return FALLBACK_CANNOT_ASSIST
        }
        return trimmed
    }
}
