package com.omrade.alarmin.expressive

import android.content.Context
import com.omrade.alarmin.birthdays.BirthdayReceiver
import com.omrade.alarmin.events.EventRows
import com.omrade.alarmin.events.EventStore

internal typealias ModernEventRow = EventRows.Row

internal object EventsData {
    fun list(context: Context): List<ModernEventRow> = EventRows.list(context)

    fun load(context: Context, id: Long, expectedKey: String): EventStore.Event =
        EventStore.get(context, id)?.takeIf { it.key == expectedKey }
            ?: throw IllegalStateException("Event is no longer in the working database")

    fun changed(context: Context) {
        EventStore.refresh(context)
        BirthdayReceiver.updateAll(context)
    }
}
