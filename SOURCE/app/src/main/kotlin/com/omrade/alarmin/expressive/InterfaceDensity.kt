package com.omrade.alarmin.expressive

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.omrade.alarmin.database.DatabaseSnapshots

internal enum class InterfaceDensity(
    val code: Int, val listInset: Dp, val listGap: Dp, val cardInset: Dp, val listTop: Dp,
) {
    STANDARD(0, 16.dp, 10.dp, 18.dp, 14.dp),
    MODERATE(1, 12.dp, 7.dp, 14.dp, 10.dp),
    COMPACT(2, 8.dp, 4.dp, 10.dp, 6.dp);

    companion object {
        const val KEY = "interface_density"
        fun from(code: Int): InterfaceDensity = entries.firstOrNull { it.code == code } ?: STANDARD
    }
}

// Read the working copy's setting on list entry, including a reversed screen transition.
@Composable
internal fun interfaceDensity(): InterfaceDensity {
    val context = LocalContext.current
    return remember(context, LocalScreenBackEnabled.current) {
        InterfaceDensity.from(DatabaseSnapshots.notificationPreferences(context)
            .getInt(InterfaceDensity.KEY, InterfaceDensity.STANDARD.code))
    }
}
