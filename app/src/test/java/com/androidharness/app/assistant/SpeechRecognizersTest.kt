package com.androidharness.app.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * GrapheneOS and bare AOSP builds ship no speech recognizer, so the only service that answers
 * the intent is this app's own placeholder. Picking it would look like the microphone works
 * while every request fails, so these cases must resolve to the real service or to nothing.
 */
class SpeechRecognizersTest {
    private val own = SpeechRecognizers.Service(
        "com.androidharness.app",
        "com.androidharness.app.assistant.HarnessRecognitionService",
    )
    private val google = SpeechRecognizers.Service(
        "com.google.android.googlequicksearchbox",
        "com.google.android.voicesearch.serviceapi.GoogleRecognitionService",
    )
    private val other = SpeechRecognizers.Service("com.example.stt", "com.example.stt.RecognizerService")

    @Test
    fun `the placeholder alone is not a recognizer`() {
        assertNull(SpeechRecognizers.choose(listOf(own), null, own.packageName))
    }

    @Test
    fun `an installed recognizer is used`() {
        assertEquals(other, SpeechRecognizers.choose(listOf(other), null, own.packageName))
    }

    @Test
    fun `the saved choice wins over the others`() {
        assertEquals(other, SpeechRecognizers.choose(listOf(google, other), other, own.packageName))
    }

    @Test
    fun `a saved choice that is the placeholder is skipped`() {
        assertEquals(google, SpeechRecognizers.choose(listOf(own, google), own, own.packageName))
    }

    @Test
    fun `google is preferred when nothing is saved`() {
        assertEquals(google, SpeechRecognizers.choose(listOf(other, google), null, own.packageName))
    }

    @Test
    fun `a saved choice that is gone falls back to an installed one`() {
        val gone = SpeechRecognizers.Service("com.example.gone", "com.example.gone.Service")
        assertEquals(other, SpeechRecognizers.choose(listOf(other), gone, own.packageName))
    }
}
