package com.flux.manga.ui.pages

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flux.manga.data.LocalSearchField

internal val ReferenceSearchShape = RoundedCornerShape(23.dp)
private val referenceSearchTextStyle
    @Composable get() = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.5.sp)

/** One quiet search surface for local filtering and explicit online submissions. */
@Composable
internal fun ReferenceSearchField(value: String, change: (String) -> Unit, placeholder: String,
    modifier: Modifier = Modifier, enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
    keyboardActions: KeyboardActions? = null,
    trailingIcon: (@Composable () -> Unit)? = null) {
    val action: (@Composable () -> Unit)? = trailingIcon ?: if (value.isNotEmpty()) ({
        TextButton(onClick = { change("") }, enabled = enabled) { Text("清空") }
    }) else null
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val border = if (focused && enabled) BorderStroke(1.25.dp, MaterialTheme.colorScheme.primary)
        else BorderStroke(Dp.Hairline, ReadingSurfaceStyle.outline)
    // Keep typed text and its action accessible instead of shrinking the input beside a large label.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < 300.dp || LocalDensity.current.fontScale >= 1.3f
        val fieldHeight = if (stacked) 48.dp else 46.dp
        val searchStyle = referenceSearchTextStyle
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (stacked) Text(placeholder, style = searchStyle, color = ReadingSurfaceStyle.muted)
            BasicTextField(
                value, change, modifier.fillMaxWidth().semantics { contentDescription = placeholder },
                enabled = enabled, singleLine = true,
                textStyle = searchStyle.copy(color = MaterialTheme.colorScheme.onSurface
                    .copy(alpha = if (enabled) 1f else 0.38f)),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                interactionSource = interaction,
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions ?: KeyboardActions(onSearch = { keyboard?.hide(); focus.clearFocus() }),
                decorationBox = { input ->
                    Surface(shape = ReferenceSearchShape, color = ReadingSurfaceStyle.action, border = border) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = fieldHeight)
                                .padding(start = 16.dp, end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (!stacked) DiscoverySearchGlyph()
                            Box(Modifier.weight(1f).padding(vertical = 6.dp),
                                contentAlignment = Alignment.CenterStart) {
                                if (!stacked && value.isEmpty()) Text(placeholder, style = searchStyle,
                                    color = ReadingSurfaceStyle.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                input()
                            }
                            if (!stacked && action != null) {
                                Box(Modifier.height(fieldHeight), contentAlignment = Alignment.Center) { action() }
                            }
                        }
                    }
                },
            )
            if (stacked && action != null) Box(Modifier.align(Alignment.End)) { action() }
        }
    }
}

/** Filters the already loaded library; the keyboard action only finishes text entry. */
@Composable
internal fun LibraryQueryField(query: String, change: (String) -> Unit, tag: String,
    placeholder: String = "搜索书名", enabled: Boolean = true) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    ReferenceSearchField(query, { change(it.take(200)) }, placeholder, enabled = enabled,
        modifier = Modifier.fillMaxWidth().testTag(tag),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); focus.clearFocus() }),
        trailingIcon = if (query.isNotEmpty()) ({ TextButton(onClick = { change("") }, enabled = enabled) { Text("清空") } }) else null)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LocalSearchFieldOptions(field: LocalSearchField, change: (LocalSearchField) -> Unit) {
    Text("搜索范围", style = MaterialTheme.typography.titleMedium)
    FlowRow(itemVerticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        LocalSearchField.entries.forEach { value ->
            SettingsFilterChip(selected = field == value, onClick = { change(value) }, label = { Text(value.label) },
                modifier = Modifier.testTag("local-search-field-${value.name}"))
        }
    }
}

/** Explicit network search: button and IME share the same enabled state and callback. */
@Composable
internal fun ReferenceSubmitSearchField(
    value: String, change: (String) -> Unit, placeholder: String, submit: () -> Unit,
    modifier: Modifier = Modifier, inputEnabled: Boolean = true, submitEnabled: Boolean = true,
    actionLabel: String = "搜索", actionModifier: Modifier = Modifier,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val search = { if (inputEnabled && submitEnabled) { keyboard?.hide(); focus.clearFocus(); submit() } }
    ReferenceSearchField(value, change, placeholder, modifier, enabled = inputEnabled,
        keyboardActions = KeyboardActions(onSearch = { search() }),
        trailingIcon = { TextButton(feedbackAttempt(search), enabled = inputEnabled && submitEnabled, modifier = actionModifier) { Text(actionLabel) } })
}

/** Home opens the search page without pretending to be an editable text field. */
@Composable
internal fun ReferenceSearchEntry(label: String, open: () -> Unit, modifier: Modifier = Modifier) {
    Surface(shape = ReferenceSearchShape, color = ReadingSurfaceStyle.action,
        border = BorderStroke(Dp.Hairline, ReadingSurfaceStyle.outline),
        modifier = modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open)) {
        Row(Modifier.heightIn(min = 46.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DiscoverySearchGlyph()
            Text(label, Modifier.weight(1f), style = referenceSearchTextStyle, color = ReadingSurfaceStyle.muted)
        }
    }
}
