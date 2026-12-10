package com.blindnavai.app.camera

enum class CameraMode {
    NAVIGATION_ANALYSIS,
    READING_CAPTURE
}

data class AvailableCameraOption(
    val index: Int,
    val lensFacing: Int,
    val label: String
)

sealed class CameraSessionStatus {
    data object Idle : CameraSessionStatus()
    data class Initializing(val mode: CameraMode) : CameraSessionStatus()
    data class Active(
        val mode: CameraMode,
        val hasFlashUnit: Boolean,
        val cameraIndex: Int,
        val cameraCount: Int,
        val lensFacing: Int,
        val isTorchEnabled: Boolean
    ) : CameraSessionStatus()

    data class Unavailable(val reason: String) : CameraSessionStatus()
    data class Error(val message: String) : CameraSessionStatus()
}
