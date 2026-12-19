package io.github.tebben.kist.screenshots

import android.animation.ValueAnimator
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.core.model.DateSource
import io.github.tebben.kist.core.model.DateSuggestion
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.debug.DebugDemoSeeder
import io.github.tebben.kist.screenshots.mockups.DateRow
import io.github.tebben.kist.screenshots.mockups.DatesVault
import io.github.tebben.kist.screenshots.mockups.EventDatePickerSheet
import io.github.tebben.kist.screenshots.mockups.EventSpecRow
import io.github.tebben.kist.screenshots.mockups.EventState
import io.github.tebben.kist.screenshots.mockups.MockDeck
import io.github.tebben.kist.screenshots.mockups.PickerState
import io.github.tebben.kist.screenshots.mockups.buildDateSections
import io.github.tebben.kist.ui.KistTab
import io.github.tebben.kist.ui.components.MemoryInspectorSheet
import io.github.tebben.kist.ui.components.TickerLine
import io.github.tebben.kist.ui.theme.KistTheme
import io.github.tebben.kist.ui.theme.LocalKistColors
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Design mockups for the events overview (Vault → DATES view, inspector EVENT row, EVENT DATE picker), rendered
 * from the real K·01 components over the `just seed-demo` memories. Today is pinned to Sat 2026-12-19 10:30.
 * Not a regression test of shipped UI: the DATES arrangement only exists in the test source set.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PIXEL_8_PRO, application = ScreenshotKistApplication::class)
class EventsMockupScreenshotTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()

    private lateinit var records: List<MemoryRecord>
    private lateinit var spaces: List<Space>

    @Before
    fun setUp() {
        ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 0f)
        KistClock.use(Clock.fixed(Instant.parse("2026-12-19T09:30:00Z"), ZoneId.of("Europe/Amsterdam")))
        DebugDemoSeeder.seed(app)
        runBlocking {
            records = app.container.repository.listRecentMemories(200)
            spaces = app.container.repository.listSpaces()
        }
    }

    private val today: LocalDate get() = KistClock.today()

    private fun rec(prefix: String) = records.first { it.raw.text.startsWith(prefix) }

    private fun space(code: String) = spaces.first { it.code == code }

    /** A memory that is not in the demo seed, dressed from a seeded one so it keeps a real Space and place. */
    private fun extra(base: MemoryRecord, id: Long, text: String, spaceCode: String, keepPlace: Boolean = true) = base.copy(
        raw = base.raw.copy(id = id, code = "MEM·%03d".format(id), rawText = text, editedText = null),
        space = space(spaceCode),
        place = if (keepPlace) base.place else null,
        location = if (keepPlace) base.location else null
    )

    private fun allRows(): List<DateRow> {
        val dentist = rec("Dentist check-up")
        val concert = rec("Concert Michael Prins")
        return listOf(
            DateRow(extra(concert, 901, "Concert Racoon, Ziggo Dome", "TRAVEL", keepPlace = false), LocalDate.of(2026, 10, 10), LocalTime.of(20, 30), venue = "ZIGGO DOME · AMSTERDAM"),
            DateRow(extra(dentist, 902, "Tandarts controle", "HOME"), LocalDate.of(2026, 11, 12), LocalTime.of(10, 0), venue = "STATIONSSTRAAT 12"),
            DateRow(extra(rec("Order M3"), 903, "Verjaardag oma", "HOME"), today),
            DateRow(dentist, today.plusDays(1), LocalTime.of(9, 30), venue = "STATIONSSTRAAT 12"),
            DateRow(rec("Call Marleen"), today.plusDays(1)),
            DateRow(concert, today.plusDays(2), LocalTime.of(20, 0), venue = "W2 · DEN BOSCH", copies = 2),
            DateRow(rec("NS Intercity"), today.plusDays(3), LocalTime.of(16, 10), venue = "DEN BOSCH → AMSTERDAM"),
            DateRow(rec("Verkadefabriek"), today.plusDays(9), LocalTime.of(20, 30), venue = "VERKADEFABRIEK · DEN BOSCH"),
            DateRow(
                rec("Siemens dishwasher"), LocalDate.of(2026, 12, 31), due = true,
                title = "Coolblue B.V.", amount = "€ 649,00", amountNote = "Siemens dishwasher"
            ),
            DateRow(rec("KLM KL1125"), today.plusDays(21), LocalTime.of(8, 40), venue = "AMSTERDAM → COPENHAGEN"),
            DateRow(
                extra(concert, 904, "Festival weekend — 3-day pass + camping", "TRAVEL", keepPlace = false),
                LocalDate.of(2027, 1, 15), endDate = LocalDate.of(2027, 1, 17)
            )
        )
    }

    private fun vaultTicker() = TickerLine("VAULT", "%03d memories · %d spaces".format(records.size, spaces.size))

    /** Opens at today: the TODAY bar near the top, the last past month peeking above it. */
    private fun todayListState(): LazyListState {
        // Items: OCT bar, Racoon, NOV bar, Tandarts, TODAY bar … → the last past month sits just above TODAY.
        return LazyListState(firstVisibleItemIndex = 2)
    }

    @Composable
    private fun DatesScreen(
        rows: List<DateRow> = allRows(),
        query: String = "",
        viewKeyOpen: Boolean = false,
        listState: LazyListState? = null,
        emptyText: String? = null
    ) {
        val searching = query.isNotBlank()
        val colors = LocalKistColors.current
        MockDeck(
            activeTab = KistTab.VAULT,
            ticker = if (searching) TickerLine("FIND", "${rows.size} hits for \u201c$query\u201d · MIX") else vaultTicker(),
            counter = if (searching) rows.size else records.size,
            counterLabel = if (searching) "HITS" else "MEM",
            counterColor = if (searching) colors.find else null
        ) {
            DatesVault(
                sections = buildDateSections(rows, today),
                listState = listState ?: remember { todayListState() },
                query = query,
                viewKeyOpen = viewKeyOpen,
                emptyText = emptyText
            )
        }
    }

    private fun render(name: String, content: @Composable () -> Unit) {
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { it.setContent { KistTheme(darkTheme = isSystemInDarkTheme()) { content() } } }
            repeat(8) {
                Thread.sleep(250)
                composeRule.mainClock.advanceTimeBy(500)
            }
            composeRule.waitForIdle()
            composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/events-overview/$name.png")
        }
    }

    @Composable
    private fun Inspector(record: MemoryRecord, state: EventState) {
        DatesScreen()
        MemoryInspectorSheet(
            record = record,
            spaces = spaces,
            mediaFile = app.container.mediaFileFor(record.raw.mediaRelPath),
            onAssignSpace = {},
            onEditText = {},
            onDeleteMemory = {},
            onOpenMedia = {},
            onDismiss = {},
            eventRow = { number -> EventSpecRow(number, state) }
        )
    }

    /** The concert e-ticket, with the date line the OCR read off the PDF. */
    private fun concertTicket(): MemoryRecord {
        val concert = rec("Concert Michael Prins")
        return concert.copy(
            derived = concert.derived.copy(
                ocrText = "Willem Twee Poppodium\nMichael Prins Live\nMa 21 dec · Aanvang 20:00\nPrijs € 24,50\nBoschdijkstraat 100, Den Bosch"
            )
        )
    }

    @Test
    @Config(qualifiers = "+night")
    fun dark01DatesUpcoming() = render("dark_01_dates_upcoming") { DatesScreen() }

    @Test
    @Config(qualifiers = "+night")
    fun dark02ViewKeyOpen() = render("dark_02_dates_view_key_open") { DatesScreen(viewKeyOpen = true) }

    @Test
    @Config(qualifiers = "+night")
    fun dark03PastSearch() = render("dark_03_dates_past_search") {
        val rows = allRows().filter { it.title.contains("tandarts", true) || it.title.startsWith("Dentist") }
        DatesScreen(rows = rows, query = "tandarts", listState = remember { LazyListState() })
    }

    @Test
    @Config(qualifiers = "+night")
    fun dark04InspectorDetected() = render("dark_04_inspector_event_detected") {
        Inspector(concertTicket(), EventState.Detected("MON 21 DEC 20:00", "Ma 21 dec · Aanvang 20:00"))
    }

    @Test
    @Config(qualifiers = "+night")
    fun dark04bInspectorNotAnEvent() = render("dark_04b_inspector_not_an_event_undo") {
        Inspector(concertTicket(), EventState.Removed)
    }

    @Test
    @Config(qualifiers = "+night")
    fun dark05InspectorEmpty() = render("dark_05_inspector_event_empty") {
        Inspector(rec("Call Marleen"), EventState.Empty)
    }

    @Test
    @Config(qualifiers = "+night")
    fun dark06InspectorSetByYou() = render("dark_06_inspector_set_by_you") {
        Inspector(rec("Call Marleen"), EventState.SetByYou("SUN 20 DEC"))
    }

    @Test
    @Config(qualifiers = "+night")
    fun dark07EventDatePicker() = render("dark_07_event_date_picker") {
        DatesScreen()
        EventDatePickerSheet(
            PickerState(
                current = LocalDate.of(2027, 3, 2),
                time = "08:30",
                found = listOf(
                    // "02-03 08:30": read day-first, the month-first reading one tap away.
                    DateSuggestion(LocalDate.of(2027, 3, 2), DateSource.TEXT, "IN TEXT · 02-03", alternate = LocalDate.of(2027, 2, 3)),
                    DateSuggestion(LocalDate.of(2027, 1, 15), DateSource.TEXT, "IN TEXT")
                )
            )
        )
    }

    @Test
    @Config(qualifiers = "+night")
    fun dark08DatesEmpty() = render("dark_08_dates_empty") {
        DatesScreen(
            rows = emptyList(),
            listState = remember { LazyListState() },
            emptyText = "No dates ahead. Tickets and notes with a date land here. Open any memory → EVENT to add one."
        )
    }

    @Test
    fun light01DatesUpcoming() = render("light_01_dates_upcoming") { DatesScreen() }
}
