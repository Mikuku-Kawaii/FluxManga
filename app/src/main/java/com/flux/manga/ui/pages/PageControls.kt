package com.flux.manga.ui.pages

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.flux.manga.R
import com.flux.manga.ui.LucideIcon

/** The enclosing row owns the interaction and accessibility state. */
@Composable
internal fun SelectionMark(checked: Boolean, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    val fill = referenceStateColor(if (checked) colors.primary else colors.surface)
    Box(Modifier.padding(horizontal = 6.dp).size(23.dp).alpha(if (enabled) 1f else .45f)
        .background(fill, CircleShape)
        .border(1.5.dp, if (checked) colors.primary else colors.outline, CircleShape),
        contentAlignment = Alignment.Center) {
        if (checked) LucideIcon(R.drawable.lucide_check, Modifier.size(16.dp), colors.onPrimary)
    }
}

@Composable
internal fun PageMenu(expanded: Boolean, onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    DropdownMenu(expanded, onDismissRequest, shape = ReadingSurfaceStyle.cardShape,
        modifier = Modifier.widthIn(min = 172.dp, max = 312.dp),
        containerColor = ReadingSurfaceStyle.card, tonalElevation = 0.dp, shadowElevation = 6.dp,
        border = ReadingSurfaceStyle.border, content = content)
}

@Composable
internal fun PageMenuItem(text: @Composable () -> Unit, onClick: () -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, checked: Boolean? = null, destructive: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val chosen = checked == true
    val ink = when {
        destructive -> colors.error
        chosen -> colors.onPrimaryContainer
        else -> colors.onSurface
    }
    DropdownMenuItem(text = { ProvideTextStyle(MaterialTheme.typography.bodyMedium) { text() } },
        onClick = onClick, enabled = enabled, contentPadding = PaddingValues(horizontal = 12.dp),
        colors = MenuDefaults.itemColors(textColor = ink, trailingIconColor = ink),
        trailingIcon = if (chosen) ({ LucideIcon(R.drawable.lucide_check, Modifier.size(18.dp)) }) else null,
        modifier = modifier.padding(horizontal = 6.dp).clip(MaterialTheme.shapes.small)
            .background(if (chosen) colors.primaryContainer else Color.Transparent)
            .semantics { if (checked != null) selected = checked })
}

@Composable
internal fun MenuTrigger(label: String, expanded: Boolean, open: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 38.dp) {
        TextButton(open, modifier.heightIn(min = 34.dp), shape = ReadingSurfaceStyle.capsuleShape,
            colors = ButtonDefaults.textButtonColors(
                containerColor = if (expanded) colors.primaryContainer else ReadingSurfaceStyle.action,
                contentColor = if (expanded) colors.onPrimaryContainer else colors.onSurface),
            border = if (expanded) null else BorderStroke(Dp.Hairline, ReadingSurfaceStyle.outline),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(6.dp))
            LucideIcon(if (expanded) R.drawable.lucide_chevron_up else R.drawable.lucide_chevron_down, Modifier.size(14.dp))
        }
    }
}
