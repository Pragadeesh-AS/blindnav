package com.blindnavai.app.utilities

object SafetyConstants {
    const val EFFICIENTDET_MODEL_ASSET = "models/efficientdet_lite0.tflite"
    const val EFFICIENTDET_MODEL_SHA256 =
        "0720BF247BD76E6594EA28FA9C6F7C5242BE774818997DBBEFFC4DA460C723BB"
    const val EFFICIENTDET_EXPECTED_BYTES = 4_602_795L
    const val VOSK_WAKE_MODEL_ASSET = "models/vosk-model-small-en-us"
    const val STARTUP_READY_ANNOUNCEMENT =
        "BlindNav is ready."

    const val SHORT_DISCLAIMER =
        "Supplementary assistive tool only. Never replaces a white cane or guide dog."

    const val FULL_DISCLAIMER =
        "BlindNav AI is a supplementary assistive tool for audio obstacle alerts, text reading, " +
            "and local compass guidance. It does NOT replace a white cane, guide dog, human guide, " +
            "or mobility training. Camera detection cannot reliably detect curbs, stairs, drop-offs, " +
            "glass doors, or fast-moving hazards."

    const val DEFAULT_SPEECH_RATE = 1.05f
    const val MIN_SPEECH_RATE = 0.6f
    const val MAX_SPEECH_RATE = 2.0f
    const val DEFAULT_SPEECH_PITCH = 1.0f
    const val DEFAULT_OBSTACLE_CONFIDENCE = 0.5f
    const val DEFAULT_ANNOUNCE_COOLDOWN_MS = 2500L
}
