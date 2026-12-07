package org.fossify.calendar.helpers

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.ColorDrawable
import android.os.SystemClock
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import org.fossify.calendar.R
import org.fossify.calendar.activities.EventActivity
import org.fossify.calendar.activities.MainActivity
import org.fossify.calendar.adapters.EventListWidgetAdapter
import org.fossify.calendar.extensions.calDAVHelper
import org.fossify.calendar.extensions.calendarsDB
import org.fossify.calendar.extensions.config
import org.fossify.calendar.extensions.eventsDB
import org.fossify.calendar.extensions.eventsHelper
import org.fossify.calendar.extensions.updateNotesAndColor
import org.fossify.calendar.helpers.IcsImporter.ImportResult
import org.fossify.calendar.models.CalendarEntity
import org.fossify.calendar.models.Event
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class Bc2ColorIntegrationTest {
    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefix = UUID.randomUUID().toString()
    private val bc2 = -8168878
    private val defaultColor = -123456
    private lateinit var activity: MainActivity
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var calendar: CalendarEntity
    private lateinit var file: File
    private var calendarId = 0L

    @Before
    fun setUp() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity = it }
        calendar = CalendarEntity(null, prefix, defaultColor)
        calendarId = context.calendarsDB.insertOrUpdate(calendar)
        calendar.id = calendarId
        context.config.addDisplayCalendar(calendarId.toString())
        file = File.createTempFile("bc2", ".ics", context.cacheDir)
    }

    @After
    fun tearDown() {
        context.config.removeDisplayCalendars(setOf(calendarId.toString()))
        context.eventsDB.deleteEvents(context.eventsDB.getEventAndTasksIdsByCalendar(calendarId))
        context.calendarsDB.deleteCalendars(listOf(calendar))
        file.delete()
        scenario.close()
    }

    private fun item(id: String, fields: String, kind: String = "VEVENT") =
        "BEGIN:$kind\nUID:$prefix-$id\nDTSTART:20270101T120000Z\nSUMMARY:$id\n$fields\nEND:$kind"

    private fun writeItems(vararg items: String) {
        file.writeText(("BEGIN:VCALENDAR\n" + items.joinToString("\n") + "\nEND:VCALENDAR\n").replace("\n", "\r\n"))
    }

    private fun importFile() = IcsImporter(activity).importEvents(file.path, calendarId, 0, true)

    private fun stored(id: String): Event =
        context.eventsDB.getEventsOrTasksWithImportIds().single { it.importId == "$prefix-$id" }

    private fun displayed(event: Event, until: Long = event.endTS): List<Event> {
        var result = emptyList<Event>()
        context.eventsHelper.getEventsSync(event.startTS, until, applyTypeFilter = true) { events ->
            result = events.filter { it.id == event.id }
        }
        return result
    }

    @Test
    fun importResolvesPropertiesByScopeAndPriorityForEventsAndTasks() {
        val fields = "BC2-Color: $bc2\nCOLOR:blue\nX-FOSSIFY-EVENT-COLOR:-2"
        writeItems(
            item("notes", "DESCRIPTION:Agenda\\n\\nBC2-Co\n lor: $bc2"),
            item("literal", "DESCRIPTION:Literal\\\\nBC2-Color: -2"),
            item("property", "BC2-Color: $bc2\nBEGIN:VALARM\nBC2-Color: -1\nEND:VALARM"),
            item("plain", "BEGIN:VALARM\nDESCRIPTION:BC2-Color: -2\nBC2-Color: -1\nEND:VALARM"),
            item("forward", fields),
            item("reverse", fields.lines().reversed().joinToString("\n")),
            item("task", "BC2-Color: $bc2", "VTODO")
        )
        assertEquals(ImportResult.IMPORT_OK, importFile())
        assertEquals("Agenda", displayed(stored("notes")).single().description)
        for (id in listOf("notes", "property", "task")) {
            assertEquals(bc2, displayed(stored(id)).single().color)
        }
        assertEquals(defaultColor, displayed(stored("plain")).single().color)
        val literal = displayed(stored("literal")).single()
        assertEquals("Literal\\nBC2-Color: -2", literal.description)
        assertEquals(defaultColor, literal.color)
        assertEquals(-2, displayed(stored("forward")).single().color)
        assertEquals(-2, displayed(stored("reverse")).single().color)
    }

    @Test
    fun reimportRecoversOnlyMissingMetadataOnAnUnchangedImport() {
        val ids = listOf("legacy", "edited", "colored")
        writeItems(*ids.map { item(it, "DESCRIPTION:Agenda") }.toTypedArray())
        assertEquals(ImportResult.IMPORT_OK, importFile())
        val originalId = stored("legacy").id
        context.eventsDB.update(stored("edited").copy(description = "Personal edit", lastUpdated = 1000))
        context.eventsDB.update(stored("colored").copy(color = -2))

        writeItems(*ids.map { item(it, "DESCRIPTION:Agenda\nBC2-Color: $bc2") }.toTypedArray())
        assertEquals(ImportResult.IMPORT_OK, importFile())
        assertEquals(originalId, stored("legacy").id)
        assertEquals(bc2, displayed(stored("legacy")).single().color)
        assertEquals("Personal edit", stored("edited").description)
        assertEquals("Agenda", stored("colored").description)
        assertEquals(ImportResult.IMPORT_NOTHING_NEW, importFile())
    }

    @Test
    fun editsPreserveChangeAndClearTheMarker() {
        val event = Event(null, description = "Agenda\n\nBC2-Color: $bc2")
        event.updateNotesAndColor("Edited", bc2)
        assertEquals("Edited\n\nBC2-Color: $bc2", event.description)
        assertEquals(0, event.color)
        event.updateNotesAndColor("Edited", -2)
        assertEquals("Edited\n\nBC2-Color: -2", event.description)
        assertEquals(-2, event.color)
        event.updateNotesAndColor("Edited", 0)
        assertEquals("Edited", event.description)
        assertEquals(0, event.color)
    }

    @Test
    fun providerWithoutPalettePreservesRecurringColorThroughNotesEditAndExport() {
        val resolver = context.contentResolver
        val calendarsUri = Calendars.CONTENT_URI.buildUpon()
            .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
            .appendQueryParameter(Calendars.ACCOUNT_NAME, prefix)
            .appendQueryParameter(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL).build()
        val remote = resolver.insert(calendarsUri, ContentValues().apply {
            put(Calendars.ACCOUNT_NAME, prefix)
            put(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(Calendars.NAME, prefix)
            put(Calendars.CALENDAR_DISPLAY_NAME, prefix)
            put(Calendars.OWNER_ACCOUNT, prefix)
            put(Calendars.CALENDAR_COLOR, defaultColor)
            put(Calendars.CALENDAR_ACCESS_LEVEL, Calendars.CAL_ACCESS_OWNER)
            put(Calendars.VISIBLE, 1)
            put(Calendars.SYNC_EVENTS, 1)
        })!!
        val previousIds = context.config.caldavSyncedCalendarIds
        try {
            val remoteId = ContentUris.parseId(remote).toInt()
            calendar.caldavCalendarId = remoteId
            calendar.caldavEmail = prefix
            context.calendarsDB.insertOrUpdate(calendar)
            context.config.caldavSyncedCalendarIds = remoteId.toString()
            val start = (getNowSeconds() + DAY) * 1000L
            val remoteEvent = resolver.insert(Events.CONTENT_URI, ContentValues().apply {
                put(Events.CALENDAR_ID, remoteId)
                put(Events.TITLE, prefix)
                put(Events.DESCRIPTION, "Agenda\n\nBC2-Color: $bc2")
                put(Events.EVENT_TIMEZONE, "UTC")
                put(Events.DTSTART, start)
                put(Events.DURATION, "PT1H")
                put(Events.RRULE, "FREQ=DAILY;COUNT=2")
            })!!
            context.calDAVHelper.refreshCalendars(false, false) {}
            val uid = "$CALDAV-$remoteId-" + ContentUris.parseId(remoteEvent)
            val event = context.eventsDB.getEventWithImportId(uid)!!
            val occurrences = displayed(event, event.endTS + 2L * DAY)
            assertEquals(listOf(bc2, bc2), occurrences.map { it.color })
            assertTrue(occurrences.all { it.description == "Agenda" })
            assertEditorAndWidget(event)

            event.updateNotesAndColor("Edited agenda", bc2)
            context.calDAVHelper.updateCalDAVEvent(event)
            context.calDAVHelper.refreshCalendars(false, false) {}
            val synced = context.eventsDB.getEventWithImportId(uid)!!
            assertEquals("Edited agenda\n\nBC2-Color: $bc2", synced.description)
            assertEquals(0, synced.color)

            val done = CountDownLatch(1)
            var exported: IcsExporter.ExportResult? = null
            IcsExporter(context).exportEvents(file.outputStream(), listOf(synced), false) {
                exported = it
                done.countDown()
            }
            assertTrue(done.await(10, TimeUnit.SECONDS))
            assertEquals(IcsExporter.ExportResult.EXPORT_OK, exported)
            context.eventsDB.deleteEvents(listOf(synced.id!!))
            assertEquals(ImportResult.IMPORT_OK, importFile())
            val imported = context.eventsDB.getEventWithImportId(uid)!!
            assertEquals(synced.description, imported.description)
            assertEquals(bc2, displayed(imported).single().color)
        } finally {
            context.config.caldavSyncedCalendarIds = previousIds
            resolver.delete(ContentUris.withAppendedId(calendarsUri, ContentUris.parseId(remote)), null, null)
        }
    }

    private fun assertEditorAndWidget(event: Event) {
        val intent = Intent(context, EventActivity::class.java).putExtra(EVENT_ID, event.id!!)
        ActivityScenario.launch<EventActivity>(intent).use { editor ->
            val deadline = SystemClock.elapsedRealtime() + 10000
            var matches = false
            while (!matches && SystemClock.elapsedRealtime() < deadline) {
                editor.onActivity {
                    val swatch = it.findViewById<View>(R.id.event_color)
                    if (swatch.width > 0 && swatch.height > 0 && swatch.isShown) {
                        val image = Bitmap.createBitmap(swatch.width, swatch.height, Bitmap.Config.ARGB_8888)
                        swatch.draw(Canvas(image))
                        matches = image.getPixel(image.width / 2, image.height / 2) == bc2 &&
                            it.findViewById<EditText>(R.id.event_description).text.toString() == "Agenda"
                        image.recycle()
                    }
                }
                if (!matches) SystemClock.sleep(50)
            }
            assertTrue("Editor should show the BC2 swatch and only the visible notes", matches)
        }

        // Launching the editor can destroy the original MainActivity.
        scenario.close()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity = it }

        val widget = EventListWidgetAdapter(context, Intent().putExtra(EVENT_LIST_PERIOD, 4 * DAY))
        widget.onDataSetChanged()
        val colors = mutableListOf<Int>()
        scenario.onActivity {
            for (position in 0 until widget.getCount()) {
                val row = widget.getViewAt(position).apply(it, FrameLayout(it))
                if (row.findViewById<TextView>(R.id.event_item_title)?.text?.toString() == prefix) {
                    colors.add((row.findViewById<View>(R.id.event_item_color_bar).background as ColorDrawable).color)
                }
            }
        }
        assertEquals(listOf(bc2, bc2), colors)
    }
}
