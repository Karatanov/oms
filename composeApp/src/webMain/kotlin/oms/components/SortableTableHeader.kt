package oms.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import oms.localization.LocalizationManager
import oms.theme.OmsDimensions

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SortableTableHeader(
    title: String,
    selected: Boolean,
    ascending: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
    numeric: Boolean = false,
    height: Dp = OmsDimensions.TableHeaderHeight,
    maxLines: Int = 2
) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val mobile = oms.layout.LocalMobileLayout.current
    val accent = MaterialTheme.colorScheme.primary
    val divider = MaterialTheme.colorScheme.outlineVariant
    var focused by remember { mutableStateOf(false) }
    val visibilityRequester = remember { BringIntoViewRequester() }
    LaunchedEffect(focused) {
        if (focused) {
            withFrameNanos { }
            visibilityRequester.bringIntoView()
        }
    }
    val sortDescription = LocalizationManager.t(
        if (!selected) "not_sorted" else if (ascending) "sorted_ascending_state" else "sorted_descending_state"
    )
    val sortAction = LocalizationManager.t(
        when {
            !selected -> "table_sort_column"
            ascending -> "table_sort_descending"
            else -> "table_sort_ascending"
        }
    )
    OmsTooltipBox(
        modifier = modifier,
        tooltip = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.labelLarge)
                if (selected) Text(sortDescription, style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(
                        when {
                            !selected -> Icons.Default.UnfoldMore
                            ascending -> Icons.Default.ArrowDownward
                            else -> Icons.Default.ArrowUpward
                        },
                        contentDescription = null, modifier = Modifier.size(14.dp)
                    )
                    Text(sortAction, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    ) {
    oms.components.WorkspaceTextButton(
        onClick = onClick,
        interactionSource = interactions,
        modifier = Modifier.fillMaxWidth().height(height).buttonHandCursor()
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
            .drawBehind {
                if (!mobile) {
                    val x = size.width - .5f
                    val inset = 8.dp.toPx()
                    drawLine(divider, Offset(x, inset), Offset(x, size.height - inset), 1f)
                }
                if (selected && !mobile) {
                    val stroke = 2.dp.toPx()
                    val y = size.height - stroke / 2
                    drawLine(accent, Offset(0f, y), Offset(size.width, y), stroke)
                }
            }
            .bringIntoViewRequester(visibilityRequester)
            .onFocusChanged { focused = it.isFocused }
            .then(if (focused) Modifier.border(2.dp, MaterialTheme.colorScheme.primary) else Modifier)
            .semantics {
                stateDescription = sortDescription
                this.onClick(label = sortAction, action = null)
            },
        shape = androidx.compose.ui.graphics.RectangleShape,
        contentPadding = PaddingValues(vertical = 4.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
    ) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(title, Modifier.fillMaxWidth().padding(start = if (numeric) 6.dp else 8.dp, end = 24.dp), style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            if (selected || hovered || focused || mobile) Icon(
                when {
                    !selected -> Icons.Default.UnfoldMore
                    ascending -> Icons.Default.ArrowUpward
                    else -> Icons.Default.ArrowDownward
                },
                null,
                Modifier.align(Alignment.CenterEnd).padding(end = 4.dp).size(if (selected) 16.dp else 14.dp),
                tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .6f)
            )
        }
    }
}
}
