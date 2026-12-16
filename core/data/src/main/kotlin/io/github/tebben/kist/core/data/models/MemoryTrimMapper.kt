package io.github.tebben.kist.core.data.models

import android.content.ComponentCallbacks2
import io.github.tebben.kist.core.model.MemoryPressureLevel

/** Maps Android `Application.onTrimMemory` constants onto pure-JVM [MemoryPressureLevel]s. */
object MemoryTrimMapper {

    @Suppress("DEPRECATION")
    fun fromTrimLevel(level: Int): MemoryPressureLevel? = when {
        level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> MemoryPressureLevel.CRITICAL

        level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE ||
            level == ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE -> MemoryPressureLevel.MODERATE

        level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> MemoryPressureLevel.BACKGROUND

        else -> null
    }
}
