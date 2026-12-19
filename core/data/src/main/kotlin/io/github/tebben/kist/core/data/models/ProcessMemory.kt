package io.github.tebben.kist.core.data.models

import android.app.ActivityManager
import android.content.Context
import android.os.Debug

/** One reading of this app's RAM and the phone's free RAM, for the Local Engine **Model memory** readout. */
data class MemorySnapshot(
    /** The app's total PSS: Java + native + graphics (GPU buffers on the Pixel) + mapped model files it touched. */
    val appPssBytes: Long,
    val nativeHeapBytes: Long,
    val graphicsBytes: Long?,
    val phoneAvailableBytes: Long,
    val phoneTotalBytes: Long,
    val phoneLowMemory: Boolean
)

/**
 * Reads RAM use the same way `adb shell dumpsys meminfo` does for one process. [appPssBytes] walks
 * `/proc/self/smaps`, which can take a few hundred milliseconds with large models mapped: call it off the
 * main thread.
 */
class ProcessMemory(context: Context) {

    private val activityManager = context.applicationContext.getSystemService(ActivityManager::class.java)

    fun appPssBytes(): Long? = runCatching {
        Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }.totalPss * 1024L
    }.getOrNull()?.takeIf { it > 0L }

    fun snapshot(): MemorySnapshot? = runCatching {
        val info = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }
        val system = ActivityManager.MemoryInfo().also { activityManager?.getMemoryInfo(it) }
        MemorySnapshot(
            appPssBytes = info.totalPss * 1024L,
            nativeHeapBytes = Debug.getNativeHeapAllocatedSize(),
            graphicsBytes = info.getMemoryStat("summary.graphics")?.toLongOrNull()?.times(1024L),
            phoneAvailableBytes = system.availMem,
            phoneTotalBytes = system.totalMem,
            phoneLowMemory = system.lowMemory
        )
    }.getOrNull()
}
