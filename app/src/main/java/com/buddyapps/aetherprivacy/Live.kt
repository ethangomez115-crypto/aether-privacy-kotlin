package com.buddyapps.aetherprivacy

import kotlinx.coroutines.flow.MutableStateFlow

/** Small bus between the shield service and the dashboard. */
object Live {
    val running = MutableStateFlow(false)
    val angle = MutableStateFlow(0f)
    val darkness = MutableStateFlow(0f)
    val sensorKind = MutableStateFlow(0)
    val faceState = MutableStateFlow(0)
    val faceLabel = MutableStateFlow("Camera off")
    val faceSize = MutableStateFlow(0f)
    val faceOffset = MutableStateFlow(0f)
}
