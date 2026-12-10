package com.blindnavai.app.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeWordMatcherTest {

    @Test
    fun handsFreeCommandsRequireACompleteRecognizedPhrase() {
        assertEquals("open settings", WakeWordMatcher.extractFinalCommand("""{"text":"open settings"}"""))
        assertNull(WakeWordMatcher.extractFinalCommand("""{"partial":"open settings"}"""))
        assertNull(WakeWordMatcher.extractFinalCommand("""{"text":"[unk] open settings"}"""))
        assertNull(WakeWordMatcher.extractFinalCommand("""{"text":"blind nav"}"""))
    }

    @Test
    fun extractWakePhrase_detectsHeyBlindNavFromVoskPartialAndFinalJson() {
        assertEquals(
            "Hey BlindNav",
            WakeWordMatcher.extractWakePhrase("""{"partial": "hey blindnav"}""")
        )
        assertEquals(
            "Hey BlindNav",
            WakeWordMatcher.extractWakePhrase("""{"partial": "hey blind nav"}""")
        )
        assertEquals(
            "Hey BlindNav",
            WakeWordMatcher.extractWakePhrase("""{"text": "blind nav"}""")
        )
        assertEquals(
            "Hey BlindNav",
            WakeWordMatcher.extractWakePhrase("""{"text": "uh hey blindnav please"}""")
        )
    }

    @Test
    fun extractWakePhrase_ignoresUnkAndUnrelatedJson() {
        assertNull(WakeWordMatcher.extractWakePhrase(null))
        assertNull(WakeWordMatcher.extractWakePhrase(""))
        assertNull(WakeWordMatcher.extractWakePhrase("""{"partial": ""}"""))
        assertNull(WakeWordMatcher.extractWakePhrase("""{"partial": "[unk]"}"""))
        assertNull(WakeWordMatcher.extractWakePhrase("""{"text": "[unk] hello world"}"""))
        assertNull(WakeWordMatcher.extractWakePhrase("""{"text": "open settings"}"""))
    }

    @Test
    fun shouldCaptureMicrophone_enforcesForegroundPermissionAndTtsAntiEchoRules() {
        assertTrue(
            WakeWordMatcher.shouldCaptureMicrophone(
                wakeWordEnabled = true,
                isForeground = true,
                hasMicPermission = true,
                isSuppressedForTtsOrCapture = false
            )
        )
        assertFalse(
            WakeWordMatcher.shouldCaptureMicrophone(
                wakeWordEnabled = false,
                isForeground = true,
                hasMicPermission = true,
                isSuppressedForTtsOrCapture = false
            )
        )
        assertFalse(
            WakeWordMatcher.shouldCaptureMicrophone(
                wakeWordEnabled = true,
                isForeground = false,
                hasMicPermission = true,
                isSuppressedForTtsOrCapture = false
            )
        )
        assertFalse(
            WakeWordMatcher.shouldCaptureMicrophone(
                wakeWordEnabled = true,
                isForeground = true,
                hasMicPermission = false,
                isSuppressedForTtsOrCapture = false
            )
        )
        assertFalse(
            WakeWordMatcher.shouldCaptureMicrophone(
                wakeWordEnabled = true,
                isForeground = true,
                hasMicPermission = true,
                isSuppressedForTtsOrCapture = true
            )
        )
    }
}
