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
import io.github.tebben.kist.ui.index.BackupEntry
import io.github.tebben.kist.ui.index.BackupOrigin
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

    private val active = DriveBackupUi(
        account = "you@gmail.com",
        on = true,
        last = "Today, 03:15",
        next = "Tonight, on Wi-Fi while charging",
        entries = listOf(
            BackupEntry("1", "Today, 03:15", BackupOrigin.AUTOMATIC, "3 new photos · 4,1 MB"),
            BackupEntry("2", "Yesterday, 21:40", BackupOrigin.BY_HAND, "12 new photos · 38 MB"),
            BackupEntry("3", "Yesterday, 03:15", BackupOrigin.AUTOMATIC, "Only notes · 1,2 MB"),
            BackupEntry("4", "Mon 14 Dec, 20:05", BackupOrigin.FILE, "Everything · 734 MB"),
            BackupEntry("5", "Mon 14 Dec, 03:15", BackupOrigin.AUTOMATIC, "1 new photo · 2,6 MB")
        )
    )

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
            SetBody(Modifier.padding(top = 14.dp)) { DriveBackupPage(state, {}, {}, {}, {}, {}) }
        }
    }

    @Test fun off() = page("19_drive_off", null)

    @Test fun active() = page("19b_drive_active", active)

    @Test fun running() = page("19c_drive_running", active.copy(running = "By hand · photo 5 of 12 · 41 %" to 0.41f))

    @Test fun problem() = page(
        "19d_drive_problem",
        active.copy(
            last = "Mon 14 Dec, 03:15",
            next = "After you sign in",
            problem = "Google signed Kist out, so nothing was backed up for 2 days." to "Sign in again",
            entries = active.entries.takeLast(1)
        )
    )

    @Test fun connect() = shot("19e_drive_connect") {
        val c = LocalIndexColors.current
        Box(Modifier.fillMaxSize().background(c.sunk), contentAlignment = Alignment.BottomCenter) {
            Column(Modifier.fillMaxWidth().background(c.bg)) {
                IxRule(thick = c.ruleThick + 1.dp)
                Column(Modifier.fillMaxWidth().padding(18.dp)) { ConnectDriveContent("GQVQ-JKEC", {}, {}) }
            }
        }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun themes() = listOf("dark", "light")
    }
}
