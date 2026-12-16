package io.github.tebben.kist.screenshots

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.MainActivity
import io.github.tebben.kist.core.engine.SummaryLanguage
import io.github.tebben.kist.core.model.LocalModelInfo
import io.github.tebben.kist.core.model.ModelRole
import io.github.tebben.kist.core.model.ModelStatus
import io.github.tebben.kist.core.model.ModelTransferProgress
import io.github.tebben.kist.lock.AppLockState
import io.github.tebben.kist.lock.LockScreen
import io.github.tebben.kist.lock.LockTimeout
import io.github.tebben.kist.core.engine.backup.BackupManifest
import io.github.tebben.kist.ui.engine.AppLockCard
import io.github.tebben.kist.ui.engine.BackupCard
import io.github.tebben.kist.ui.engine.BackupUiState
import io.github.tebben.kist.ui.engine.BackupWorkingDialog
import io.github.tebben.kist.ui.engine.ConfirmRestoreDialog
import io.github.tebben.kist.ui.engine.ExportPassphraseContent
import io.github.tebben.kist.ui.engine.LastBackupInfo
import io.github.tebben.kist.ui.engine.RestorePassphraseContent
import io.github.tebben.kist.ui.engine.ModelSpecCard
import io.github.tebben.kist.ui.engine.SummaryLanguageCard
import io.github.tebben.kist.ui.stream.StreamScreen
import io.github.tebben.kist.ui.theme.KistSpacing
import io.github.tebben.kist.ui.theme.KistTheme
import io.github.tebben.kist.ui.theme.LocalKistColors
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import io.github.tebben.kist.core.model.VectorCoverage
import io.github.tebben.kist.ui.engine.CompareColumn
import io.github.tebben.kist.ui.engine.CompareHit
import io.github.tebben.kist.ui.engine.SearchCompareCard
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Focused states that are hard to reach from a fresh install: model actions, attachments, processing cards. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_8_PRO, application = ScreenshotKistApplication::class)
open class ComponentScreenshotTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    protected open val theme: String = "light"

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    private fun shot(name: String) {
        composeRule.mainClock.advanceTimeBy(1_500)
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$theme/$name.png")
    }

    private fun render(name: String, content: @Composable () -> Unit) {
        // ui-test-manifest is debug-only, so register the host activity for the release unit-test variant too.
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { it.setContent { KistTheme { content() } } }
            shot(name)
        }
    }

    @Test
    fun modelActionStates() = render("10_model_actions") {
        val colors = LocalKistColors.current
        Column(
            modifier = Modifier.fillMaxSize().background(colors.canvas).padding(KistSpacing.screenPad),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("MODEL ACTION STATES", style = MaterialTheme.typography.labelMedium, color = colors.muted)
            listOf(
                model("EmbeddingGemma 300M", ModelRole.EMBEDDING, ModelStatus.NOT_DOWNLOADED, badge = "RECOMMENDED"),
                model(
                    "PaddleOCR Mobile", ModelRole.OCR, ModelStatus.DOWNLOADING,
                    progress = ModelTransferProgress(9_000_000, 21_400_000, "det.onnx", 1, 3)
                ),
                model("Gemma 4 E2B", ModelRole.LLM_VISION, ModelStatus.DOWNLOADED, selected = true),
                model("Gemma 4 E4B", ModelRole.LLM_VISION, ModelStatus.ACTIVE, selected = true, badge = "MAX QUALITY")
            ).forEach { info ->
                ModelSpecCard(info, {}, {}, {}, {}, {}, {}, {})
            }
        }
    }

    /** ADR 0015: the experimental EmbeddingGemma 2 card next to the default, and the Kist Dev search compare. */
    @Test
    fun searchModelsAndCompare() = render("26_search_models") {
        val colors = LocalKistColors.current
        Column(
            modifier = Modifier.fillMaxSize().background(colors.canvas).padding(KistSpacing.screenPad),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val catalog = io.github.tebben.kist.core.engine.ModelCatalog
            ModelSpecCard(
                catalog.findById(catalog.EMBEDDING_GEMMA_ID)!!.copy(status = ModelStatus.ACTIVE, isSelectedForRole = true),
                {}, {}, {}, {}, {}, {}, {}
            )
            ModelSpecCard(
                catalog.findById(catalog.EMBEDDING_GEMMA_2_ID)!!.copy(status = ModelStatus.DOWNLOADED),
                {}, {}, {}, {}, {}, {}, {}
            )
            SearchCompareCard(
                columns = listOf(
                    CompareColumn(
                        modelId = catalog.EMBEDDING_GEMMA_ID,
                        displayName = "EmbeddingGemma 300M",
                        coverage = VectorCoverage(412, 0),
                        textHits = listOf(
                            CompareHit(88, "MEM·088 · Fietsenmaker: band geplakt, € 12,50", 0.512),
                            CompareHit(301, "MEM·301 · Route naar Utrecht langs de Vecht", 0.388)
                        ),
                        photoHits = emptyList(),
                        queryMs = 41
                    ),
                    CompareColumn(
                        modelId = catalog.EMBEDDING_GEMMA_2_ID,
                        displayName = "EmbeddingGemma 2",
                        coverage = VectorCoverage(412, 157),
                        textHits = listOf(
                            CompareHit(88, "MEM·088 · Fietsenmaker: band geplakt, € 12,50", 0.547),
                            CompareHit(214, "MEM·214 · A bicycle leaning against a canal railing", 0.431)
                        ),
                        photoHits = listOf(
                            CompareHit(214, "MEM·214 · A bicycle leaning against a canal railing", 0.291),
                            CompareHit(377, "MEM·377 · Zaterdag in het Vondelpark", 0.268),
                            CompareHit(120, "MEM·120 · Market stall in Haarlem", 0.198, kept = false)
                        ),
                        queryMs = 63
                    )
                ),
                isRunning = false,
                onCompare = {}
            )
        }
    }

    /** The home-screen widget layout (RemoteViews XML) on a plain wallpaper, at 4×1 cell size. */
    @Test
    fun quickCaptureWidget() = render("13_quick_capture_widget") {
        Column(
            modifier = Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF3A4A5A)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            listOf(64.dp, 80.dp).forEach { h ->
                androidx.compose.ui.viewinterop.AndroidView(
                    factory = { ctx ->
                        android.view.LayoutInflater.from(ctx).inflate(io.github.tebben.kist.R.layout.widget_quick_capture, null)
                    },
                    modifier = Modifier.fillMaxWidth().height(h)
                )
            }
        }
    }

    @Test
    fun composerWithAttachment() {
        val image = File(app.cacheDir, "IMG_20261216_1412.png")
        image.outputStream().use { sampleBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        Robolectric.setupContentProvider(TestAttachmentProvider::class.java, TestAttachmentProvider.AUTHORITY)
        val uri = Uri.parse("content://${TestAttachmentProvider.AUTHORITY}/${image.name}")
        render("11_composer_attachment") {
            StreamScreen(
                memories = emptyList(),
                draftText = "Train ticket to Utrecht",
                draftMediaUri = uri,
                enginePillLabel = "LOCAL · FALLBACK",
                isEngineDownloading = false,
                hasActiveEngine = false,
                onDraftTextChange = {},
                onDraftMediaChange = {},
                onSubmitCapture = {},
                onSelectMemory = {},
                onOpenMedia = {},
                onOpenEngine = {},
                resolveMediaFile = { null }
            )
        }
    }

    @Test
    fun streamWhileProcessing() {
        runBlocking {
            val repo = app.container.repository
            repo.captureQuickMemory("Wifi password at the cabin in Ommen: forest-otter-42", scheduleAsyncEnrichment = false)
                ?.let { repo.enrichMemory(it.raw.id) }
            repo.captureQuickMemory("Paid € 34,50 for the new bike lights at Halfords", scheduleAsyncEnrichment = false)
                ?.let { repo.enrichMemory(it.raw.id) }
            // Left un-enriched: these stay PENDING, so the cards show their processing state.
            repo.captureQuickMemory("Parking at P+R Jaarbeurs, level 3, row F", scheduleAsyncEnrichment = false)
            repo.captureQuickMemory("Kees's birthday is 2027-03-04, likes single malt", scheduleAsyncEnrichment = false)
        }
        ActivityScenario.launch(MainActivity::class.java).use { shot("12_stream_processing") }
    }

    @Test
    fun lockScreen() = render("13_lock_screen") {
        LockScreen(state = lockState(locked = true), onUnlock = {}, onLeave = {})
    }

    @Test
    fun lockScreenChecking() = render("14_lock_screen_checking") {
        LockScreen(state = lockState(locked = true, authenticating = true), onUnlock = {}, onLeave = {})
    }

    @Test
    fun appLockSettings() = render("15_app_lock_card") {
        val colors = LocalKistColors.current
        Column(
            modifier = Modifier.fillMaxSize().background(colors.canvas).padding(KistSpacing.screenPad),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("SECURITY", style = MaterialTheme.typography.labelSmall, color = colors.muted)
            AppLockCard(lockState(locked = false), isDevBuild = false, onSetEnabled = {}, onSetTimeout = {})
            Text("NO SCREEN LOCK SET", style = MaterialTheme.typography.labelSmall, color = colors.muted)
            AppLockCard(
                lockState(locked = false, deviceSecure = false, enabled = false),
                isDevBuild = true,
                onSetEnabled = {},
                onSetTimeout = {}
            )
        }
    }

    @Test
    fun summaryLanguageSettings() = render("16_summary_language_card") {
        val colors = LocalKistColors.current
        Column(
            modifier = Modifier.fillMaxSize().background(colors.canvas).padding(KistSpacing.screenPad),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            listOf(
                SummaryLanguage.DEFAULT,
                SummaryLanguage.Auto,
                SummaryLanguage.fromStored("nl")
            ).forEach { language ->
                SummaryLanguageCard(language = language, onSelect = {})
            }
        }
    }

    @Test
    fun backupCard() = render("21_backup_card") {
        val colors = LocalKistColors.current
        Column(
            modifier = Modifier.fillMaxSize().background(colors.canvas).padding(KistSpacing.screenPad),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("NEVER BACKED UP", style = MaterialTheme.typography.labelSmall, color = colors.muted)
            BackupCard(lastBackup = null, busy = false, onExport = {}, onRestore = {})
            Text("AFTER AN EXPORT", style = MaterialTheme.typography.labelSmall, color = colors.muted)
            BackupCard(
                lastBackup = LastBackupInfo("2026-12-16T21:40:12", memoryCount = 312, bytes = 1_234_000_000),
                busy = false,
                onExport = {},
                onRestore = {}
            )
        }
    }

    @Test
    fun backupExportPassphrase() = render("22_backup_export_passphrase") {
        // Inline: a text field inside a dialog window never goes idle under Robolectric.
        DialogBackdrop { ExportPassphraseContent(onConfirm = {}, onDismiss = {}) }
    }

    @Test
    fun backupWorking() = render("23_backup_working") {
        BackupWorkingDialog(BackupUiState.Working("Exporting backup", "412 MB / 1,2 GB", 0.34f))
    }

    @Test
    fun backupConfirmRestore() = render("24_backup_confirm_restore") {
        ConfirmRestoreDialog(
            manifest = BackupManifest(
                createdAtIso = "2026-12-16T21:40:12",
                sourceAppId = "io.github.tebben.kist",
                sourceAppVersion = "0.1.0",
                databaseVersion = 4,
                memoryCount = 312,
                mediaCount = 120,
                mediaBytes = 1_180_000_000
            ),
            currentMemoryCount = 4,
            missingMediaCount = 0,
            currentAppId = "io.github.tebben.kist.debug",
            onConfirm = {},
            onDismiss = {}
        )
    }

    @Test
    fun backupWrongPassphrase() = render("25_backup_wrong_passphrase") {
        DialogBackdrop { RestorePassphraseContent(error = "Wrong passphrase. Try again.", onConfirm = {}, onDismiss = {}) }
    }

    @Composable
    private fun DialogBackdrop(content: @Composable () -> Unit) {
        Box(
            modifier = Modifier.fillMaxSize().background(LocalKistColors.current.canvas).padding(24.dp),
            contentAlignment = Alignment.Center
        ) { content() }
    }

    private fun lockState(
        locked: Boolean,
        authenticating: Boolean = false,
        deviceSecure: Boolean = true,
        enabled: Boolean = true
    ) = AppLockState(
        enabled = enabled,
        timeout = LockTimeout.ONE_MINUTE,
        deviceSecure = deviceSecure,
        locked = locked,
        authenticating = authenticating
    )

    private fun model(
        name: String,
        role: ModelRole,
        status: ModelStatus,
        selected: Boolean = false,
        badge: String? = null,
        progress: ModelTransferProgress? = null
    ) = LocalModelInfo(
        id = name,
        displayName = name,
        role = role,
        runtimeLabel = if (role == ModelRole.LLM_VISION) "LiteRT-LM" else "ONNX",
        sizeBytes = if (role == ModelRole.LLM_VISION) 2_600_000_000 else 216_000_000,
        license = "Apache 2.0",
        details = "On-device model for ${role.name.lowercase().replace('_', ' ')}.",
        status = status,
        isSelectedForRole = selected,
        recommendationBadge = badge,
        transferProgress = progress,
        isRuntimeWired = true
    )

    private fun sampleBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.rgb(36, 74, 120))
        val paint = Paint().apply { color = Color.rgb(232, 76, 30) }
        canvas.drawRect(40f, 120f, 280f, 200f, paint)
        paint.color = Color.WHITE
        canvas.drawCircle(160f, 70f, 30f, paint)
        return bmp
    }
}

@Config(qualifiers = "+night")
class DarkComponentScreenshotTest : ComponentScreenshotTest() {
    override val theme: String = "dark"
}
