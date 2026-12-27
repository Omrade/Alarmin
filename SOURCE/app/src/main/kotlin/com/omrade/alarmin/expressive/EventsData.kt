package com.omrade.alarmin.expressive

import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.CalendarContract
import android.provider.ContactsContract
import com.omrade.alarmin.birthdays.BirthdayContactEvents
import com.omrade.alarmin.birthdays.BirthdayReceiver
import com.omrade.alarmin.birthdays.ContactEventDate
import com.omrade.alarmin.events.EventCalendar
import com.omrade.alarmin.events.EventDates
import com.omrade.alarmin.events.EventStore
import java.text.Collator
import java.time.Instant
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId
import java.time.temporal.ChronoUnit

internal data class ModernEventRow(
    val key: String,
    val title: String,
    val date: LocalDate,
    val originalDate: LocalDate?,
    val daysUntil: Long?,
    val age: Int = -1,
    val elapsedYears: Int? = null,
    val source: Uri? = null,
    val record: EventStore.Event? = null,
) {
    val editable: Boolean get() = record?.id?.let { it > 0 } == true
}

internal object EventsData {
    fun list(context: Context): List<ModernEventRow> {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val result = mutableListOf<ModernEventRow>()
        val ids = mutableSetOf<Long>()
        val bindings = mutableSetOf<Pair<Long, String>>()
        EventStore.list(context).forEach { cached ->
            val row = if (cached.calendarId > 0) EventCalendar.refreshLinked(context, cached) else cached
            if (row.calendarEventId > 0) ids.add(row.calendarEventId)
            if (row.calendarId > 0) bindings.add(row.calendarId to row.key)
            result += eventRow(row, today)
        }
        EventCalendar.listSelected(context).forEach { row ->
            if (row.calendarEventId !in ids && (row.calendarId to row.key) !in bindings) {
                result += eventRow(row, today)
            }
        }
        BirthdayContactEvents.query(context)?.use { cursor ->
            while (cursor.moveToNext()) result += contactRow(context, cursor, today, zone)
        }
        val names = Collator.getInstance(context.resources.configuration.locales[0])
        return result.sortedWith(Comparator { first, second ->
            compareValues(first.date.isBefore(today), second.date.isBefore(today))
                .takeUnless { it == 0 } ?: first.date.compareTo(second.date).takeUnless { it == 0 }
                ?: names.compare(first.title, second.title).takeUnless { it == 0 } ?: first.key.compareTo(second.key)
        })
    }

    fun load(context: Context, id: Long, expectedKey: String): EventStore.Event =
        EventStore.get(context, id)?.takeIf { it.key == expectedKey }
            ?: throw IllegalStateException("Event is no longer in the working database")

    fun changed(context: Context) {
        EventStore.refresh(context)
        BirthdayReceiver.updateAll(context)
    }

    private fun eventRow(event: EventStore.Event, today: LocalDate): ModernEventRow {
        val next = EventDates.next(event, today)
        val stored = event.year.takeIf { it > 0 }?.let { LocalDate.of(it, event.month, event.day) }
        // A provider-only yearly DTSTART can be a technical anchor for a date without a known year.
        val original = event.originalDate()
        return ModernEventRow(
            (if (event.id > 0) "local:" else "calendar:") + event.id,
            event.title,
            next ?: stored ?: LocalDate.of(2000, event.month, event.day),
            original,
            next?.let { ChronoUnit.DAYS.between(today, it) },
            elapsedYears = original?.takeUnless { it.isAfter(today) }?.let { Period.between(it, today).years },
            source = if (event.id > 0) null
                else ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, event.calendarEventId),
            record = event,
        )
    }

    private fun contactRow(context: Context, row: Cursor, today: LocalDate, zone: ZoneId): ModernEventRow {
        fun col(name: String) = row.getColumnIndexOrThrow(name)
        val id = row.getLong(col("contact_id"))
        val lookup = row.getString(col("lookup"))
        val uri = lookup?.let { ContactsContract.Contacts.getLookupUri(id, it) }
            ?: ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, id)
        val name = row.getString(col("display_name")).orEmpty()
        val type = row.getInt(col("data2"))
        val birthday = type == ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY
        val label = ContactsContract.CommonDataKinds.Event.getTypeLabel(context.resources, type, row.getString(col("data3")))
        val title = if (birthday || label.isNullOrBlank()) name else "$name · $label"
        val date = Instant.ofEpochMilli(row.getLong(col("next_millis"))).atZone(zone).toLocalDate()
        val age = row.getInt(col("age"))
        val original = ContactEventDate.parse(row.getString(col("data1")))?.originalDate()
        return ModernEventRow("contact:" + row.getLong(col("_id")), title, date, original,
            ChronoUnit.DAYS.between(today, date).takeIf { it >= 0 },
            age = if (birthday) age else -1,
            elapsedYears = age.takeIf { !birthday && it >= 0 }, source = uri)
    }
}
