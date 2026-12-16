package com.jarvis.assistant.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptGeneratorTest {
    @Test
    fun doesNotInventFavoriteSongWhenNoneIsSaved() {
        val prompt = PromptGenerator.generateSystemPrompt(
            personality = "Professional",
            userName = "",
            favoriteSong = ""
        )

        assertTrue(prompt.contains("No favorite song is currently saved in memory."))
        assertTrue(prompt.contains("do not invent one"))
        assertFalse(prompt.contains("Tadipaar"))
    }

    @Test
    fun usesOnlyTheSavedFavoriteSong() {
        val prompt = PromptGenerator.generateSystemPrompt(
            personality = "Professional",
            userName = "",
            favoriteSong = "Midnight City"
        )

        assertTrue(prompt.contains("The user's saved favorite song is: \"Midnight City\"."))
        assertFalse(prompt.contains("Tadipaar"))
    }
}
