package com.androidharness.app.core

import kotlinx.serialization.Serializable

/** A freshly built release APK, stamped on the build tool's result so the chat can offer its download. */
@Serializable
data class ApkReceipt(
    /** Absolute path of the APK on this device. */
    val path: String = "",
    val fileName: String = "",
    val sizeBytes: Long = 0,
    val sha256: String = "",
    /** Epoch millis when the APK file was produced by this build. */
    val builtAt: Long = 0,
    /** Gradle variant or script route that produced it, e.g. "release". */
    val buildType: String = "release",
)
