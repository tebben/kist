package io.github.tebben.kist.core.engine

/**
 * How long a loaded model may sit unused before [DefaultModelLifecycleManager] frees its RAM. Applies to every
 * model (Gemma 4, EmbeddingGemma 2, PaddleOCR); a model in use or held by the ingest queue is never unloaded.
 */
enum class IdleUnloadOption(val minutes: Int, val label: String) {
    TWO_MIN(2, "2 min"),
    FIVE_MIN(5, "5 min"),
    FIFTEEN_MIN(15, "15 min"),
    NEVER(0, "never");

    /** `0` means keep loaded until Android asks for memory back. */
    val timeoutMs: Long get() = minutes * 60_000L

    companion object {
        val DEFAULT = FIVE_MIN

        fun fromStored(value: String?): IdleUnloadOption =
            entries.firstOrNull { it.name == value } ?: DEFAULT
    }
}

/**
 * Marks a model as busy for the length of one inference, so idle eviction never pulls weights out from under
 * a running call. Calls nest and may overlap; every [beginUse] needs one [endUse].
 */
interface ModelUseTracker {
    fun beginUse(modelId: String)
    fun endUse(modelId: String)

    companion object {
        val NONE: ModelUseTracker = object : ModelUseTracker {
            override fun beginUse(modelId: String) = Unit
            override fun endUse(modelId: String) = Unit
        }
    }
}

/** Runs [block] with [modelId] marked busy in this tracker. */
inline fun <T> ModelUseTracker.inUse(modelId: String, block: () -> T): T {
    beginUse(modelId)
    try {
        return block()
    } finally {
        endUse(modelId)
    }
}

/**
 * What one model's loads have cost on this phone, for the Local Engine **Model memory** readout. RAM figures are
 * the app's total PSS (Java, native and graphics) measured just before and after the load, so they include
 * anything else that ran at the same moment; `null` when no probe is wired (JVM tests) or it failed.
 */
data class ModelLoadStats(
    val modelId: String,
    val loadCount: Int = 0,
    val idleUnloadCount: Int = 0,
    val lastLoadDurationMs: Long? = null,
    val lastLoadRamDeltaBytes: Long? = null,
    val ramAfterLastLoadBytes: Long? = null,
    /** Wall-clock time the model was loaded, `null` while it is not in RAM. */
    val loadedAtMs: Long? = null,
    val lastUsedAtMs: Long? = null,
    val lastIdleUnloadAtMs: Long? = null,
    val inUse: Boolean = false
)
