package io.github.tebben.kist.screenshots

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.core.data.BackupHistoryEntry
import io.github.tebben.kist.core.data.BackupProgress
import io.github.tebben.kist.core.data.FolderBackupManager
import io.github.tebben.kist.core.data.FolderBackupStatus
import io.github.tebben.kist.core.data.RunningBackup
import io.github.tebben.kist.core.data.drive.DriveSignedOut
import io.github.tebben.kist.ui.engine.LastBackupInfo
import io.github.tebben.kist.ui.index.DeleteVersionContent
import io.github.tebben.kist.ui.index.VersionContent
import io.github.tebben.kist.ui.index.driveBackupUi
import io.github.tebben.kist.ui.index.ConnectDriveContent
import io.github.tebben.kist.ui.index.DriveBackupPage
import io.github.tebben.kist.ui.index.DriveBackupUi
import io.github.tebben.kist.ui.index.IndexDark
import io.github.tebben.kist.ui.index.IndexLight
import io.github.tebben.kist.ui.index.IxRule
import io.github.tebben.kist.ui.index.LocalIndexColors
import io.github.tebben.kist.ui.index.PageHeader
import io.github.tebben.kist.ui.index.SetBody
import io.github.tebben.kist.ui.theme.KistTheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Google Drive backup page in every state the user can meet it in. */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_7_PRO, application = ScreenshotKistApplication::class)
class DriveBackupScreenshotTest(private val theme: String) {
    private val app: KistApplication = ApplicationProvider.getApplicationContext()

    private fun version(at: String, byHand: Boolean, newFiles: Int, bytes: Long) =
        BackupHistoryEntry(at, at, byHand, memoryCount = 1284, fileCount = 412, newFiles = newFiles, newBytes = bytes)

    private val status = FolderBackupStatus(
        automatic = true,
        lastRunIso = "2026-12-16T03:15:00",
        history = listOf(
            version("2026-12-16T03:15:00", false, 3, 4_100_000),
            version("2026-12-15T21:40:00", true, 12, 38_000_000),
            version("2026-12-15T03:15:00", false, 0, 1_200_000),
            version("2026-12-14T03:15:00", false, 1, 2_600_000)
        )
    )
    private val file = LastBackupInfo("2026-12-14T20:05:00", 1280, 734_000_000)

    private fun ui(status: FolderBackupStatus = this.status, running: RunningBackup? = null) =
        driveBackupUi(status, "you@gmail.com", running, file)

    private fun shot(name: String, content: @Composable () -> Unit) {
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity {
                it.setContent {
                    val dark = theme == "dark"
                    KistTheme(darkTheme = dark) {
                        CompositionLocalProvider(LocalIndexColors provides if (dark) IndexDark else IndexLight) { content() }
                    }
                }
            }
            captureScreenRoboImage("build/outputs/roborazzi/index/$theme/$name.png")
        }
    }

    private fun page(name: String, state: DriveBackupUi?) = shot(name) {
        Column(Modifier.fillMaxSize().background(LocalIndexColors.current.bg)) {
            PageHeader("", "Backup and export", {})
            IxRule()
            SetBody(Modifier.padding(top = 14.dp)) { DriveBackupPage(state, {}, {}, {}, {}, {}, {}) }
        }
    }

    @Test fun off() = page("19_drive_off", null)

    @Test fun active() = page("19b_drive_active", ui())

    @Test fun running() = page("19c_drive_running", ui(running = RunningBackup(true, BackupProgress.Copying(16_400_000, 40_000_000))))

    @Test fun problem() = page(
        "19d_drive_problem",
        ui(
            status.copy(
                lastRunIso = "2026-12-14T03:15:00",
                signedOut = true,
                problem = FolderBackupManager.problemText(DriveSignedOut()),
                history = status.history.takeLast(1)
            )
        )
    )

    @Test fun byHandOnly() = page("19f_drive_switched_off", ui(status.copy(automatic = false)))

    @Test fun openVersion() = sheet("19g_drive_version") { VersionContent(status.history[1], {}, {}, {}) }

    @Test fun deleteVersion() = sheet("19h_drive_delete") { DeleteVersionContent(status.history[1], {}, {}) }

    @Test fun connect() = sheet("19e_drive_connect") { ConnectDriveContent("GQVQ-JKEC", {}, {}) }

    private fun sheet(name: String, content: @Composable () -> Unit) = shot(name) {
        val c = LocalIndexColors.current
        Box(Modifier.fillMaxSize().background(c.sunk), contentAlignment = Alignment.BottomCenter) {
            Column(Modifier.fillMaxWidth().background(c.bg)) {
                IxRule(thick = c.ruleThick + 1.dp)
                Column(Modifier.fillMaxWidth().padding(18.dp)) { content() }
            }
        }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun themes() = listOf("dark", "light")
    }
}
