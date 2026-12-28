package oms.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier

/** The fixed and scrolling layers render the same ordered page, including duplicate codes. */
@Composable
internal fun rememberTableRowHover(rows: List<*>): List<MutableInteractionSource> =
    remember(rows) { List(rows.size) { MutableInteractionSource() } }

@Composable
internal fun Modifier.tableRowHover(
    source: MutableInteractionSource = remember { MutableInteractionSource() }
): Modifier {
    val hovered by source.collectIsHoveredAsState()
    val target = hoverable(source)
    return if (hovered) target.background(MaterialTheme.colorScheme.primary.copy(alpha = .09f)) else target
}
