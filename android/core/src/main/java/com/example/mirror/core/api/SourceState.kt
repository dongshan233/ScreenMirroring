package com.example.mirror.core.api

/** 采集被停止的原因。normal 形态多数会走到"重新授权"，system 形态由 RecoveryController 静默重建。 */
sealed interface StopReason {
    data object UserRevoked : StopReason
    data object ScreenLocked : StopReason
    data object SystemChip : StopReason
    data object ProjectionConflict : StopReason
    data class Fatal(val cause: Throwable) : StopReason
}

sealed interface SourceState {
    data object Idle : SourceState
    data object AwaitingConsent : SourceState
    data class Running(val displayId: Int) : SourceState
    data class Stopped(val reason: StopReason) : SourceState
}
