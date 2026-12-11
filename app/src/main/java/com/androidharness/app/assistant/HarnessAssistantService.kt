package com.androidharness.app.assistant

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService

/** Bound by Android while AndroidHarness is the chosen digital assistant app. */
class HarnessAssistantService : VoiceInteractionService()

/** Hands Android one floating panel per assistant call. */
class HarnessAssistantSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = HarnessAssistantSession(this)
}

/**
 * Picks the phone's real speech recognizer. Choosing AndroidHarness as the assistant can make
 * Android route recognition to [HarnessRecognitionService], which only declines, so the app's
 * own voice input asks another installed recognizer instead (Google's first).
 *
 * A phone with no recognizer at all (GrapheneOS and other AOSP builds ship none) resolves to
 * null instead of falling back to the placeholder, so callers can say what is missing rather
 * than bind to a service that answers every request with an error.
 */
internal object SpeechRecognizers {
    /** A recognition service as the manifest declares it, kept free of Android types for tests. */
    data class Service(val packageName: String, val className: String)

    /** The service to bind to, or null when this phone has no recognizer besides our placeholder. */
    fun resolve(context: Context): ComponentName? {
        val installed = runCatching {
            context.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
                .mapNotNull { it.serviceInfo }
                .map { Service(it.packageName, it.name) }
        }.getOrDefault(emptyList())
        val configured = runCatching {
            android.provider.Settings.Secure.getString(context.contentResolver, "voice_recognition_service")
        }.getOrNull()?.let(ComponentName::unflattenFromString)
        return choose(installed, configured?.let { Service(it.packageName, it.className) }, context.packageName)
            ?.let { ComponentName(it.packageName, it.className) }
    }

    /** True when the phone has a recognizer of its own, so voice input can work at all. */
    fun isAvailable(context: Context): Boolean = resolve(context) != null

    /** A recognizer bound to the phone's own service, or null when there is none. */
    fun create(context: Context): SpeechRecognizer? =
        resolve(context)?.let { SpeechRecognizer.createSpeechRecognizer(context, it) }

    /**
     * The phone's saved choice when it is installed and is not our placeholder, otherwise any
     * installed recognizer, preferring Google's. Null when nothing is installed.
     */
    fun choose(installed: List<Service>, configured: Service?, ownPackage: String): Service? {
        val usable = installed.filter { it.packageName != ownPackage }
        if (usable.isEmpty()) return null
        return usable.firstOrNull { it == configured }
            ?: usable.firstOrNull { it.packageName.startsWith("com.google.") }
            ?: usable.first()
    }
}

/**
 * Android only accepts an assistant that also names a speech recognizer. The panel is
 * text first, so this one turns every request down instead of pretending to listen.
 */
class HarnessRecognitionService : RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        runCatching { listener?.error(SpeechRecognizer.ERROR_CLIENT) }
    }
    override fun onCancel(listener: Callback?) = Unit
    override fun onStopListening(listener: Callback?) = Unit
}
