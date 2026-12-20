package com.myassistant.app.ui.lunar

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import com.myassistant.app.ui.universe.universeGlass
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

/**
 * A text field: the label sits above a navy well whose rim brightens to dusty blue while you type.
 * Same parameters as the field it replaces, so a screen only changes the name.
 */
@Composable
fun LunarField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = Lunar.type.body,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    shape: androidx.compose.ui.graphics.Shape = Lunar.shapes.small,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val edge by animateColorAsState(
        when {
            isError -> Lunar.colors.danger.copy(alpha = 0.7f)
            focused -> Lunar.colors.accent.copy(alpha = 0.75f)
            else -> Lunar.colors.line
        },
        tween(200), label = "edge",
    )
    Column(modifier.alpha(if (enabled) 1f else 0.5f)) {
        if (label != null) {
            Box(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 6.dp)) {
                CompositionLocalProvider(
                    LocalTextStyle provides Lunar.type.label,
                    LocalContentColor provides if (focused) Lunar.colors.accent else Lunar.colors.textMuted,
                ) { label() }
            }
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth().defaultMinSize(minWidth = 120.dp),
            enabled = enabled,
            readOnly = readOnly,
            textStyle = textStyle.copy(color = Lunar.colors.text),
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            singleLine = singleLine,
            maxLines = maxLines,
            minLines = minLines,
            visualTransformation = visualTransformation,
            interactionSource = source,
            cursorBrush = SolidColor(Lunar.colors.accent),
            decorationBox = { inner ->
                Row(
                    Modifier.fillMaxWidth().then(
                        if (Themes.universe) Modifier.universeGlass(shape).background(Lunar.colors.well.copy(alpha = 0.55f))
                        else Modifier.clip(shape).background(Lunar.colors.well),
                    )
                        .drawBehind {
                            if (Themes.harbor || Themes.universe) return@drawBehind // Harbor: a flat ink well, the rim does the work.
                            // A recessed well: shade falls in from the top edge.
                            drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(
                                0f to Color.Black.copy(alpha = 0.35f), 0.3f to Color.Transparent,
                            ))
                            // Focus: moonlight gathers along the bottom edge.
                            if (focused) drawLine(
                                androidx.compose.ui.graphics.Brush.horizontalGradient(
                                    0f to Color.Transparent, 0.5f to Color(0xFFEEF2F7).copy(alpha = 0.7f), 1f to Color.Transparent,
                                    startX = size.width * 0.15f, endX = size.width * 0.85f,
                                ),
                                androidx.compose.ui.geometry.Offset(size.width * 0.15f, size.height - 1.dp.toPx()),
                                androidx.compose.ui.geometry.Offset(size.width * 0.85f, size.height - 1.dp.toPx()), 1.dp.toPx(),
                            )
                        }
                        .border(if (Themes.harbor) (if (focused) 1.5.dp else 1.dp) else if (focused) 1.2.dp else 0.8.dp, edge, shape)
                        .defaultMinSize(minHeight = 50.dp)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompositionLocalProvider(LocalContentColor provides Lunar.colors.textMuted) {
                        if (leadingIcon != null) { leadingIcon(); Spacer(Modifier.width(10.dp)) }
                        Box(Modifier.weight(1f)) {
                            if (value.isEmpty() && placeholder != null) {
                                CompositionLocalProvider(LocalTextStyle provides textStyle, LocalContentColor provides Lunar.colors.textFaint) {
                                    placeholder()
                                }
                            }
                            inner()
                        }
                        if (trailingIcon != null) { Spacer(Modifier.width(6.dp)); trailingIcon() }
                    }
                }
            },
        )
        if (supportingText != null) {
            Box(Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp)) {
                CompositionLocalProvider(
                    LocalTextStyle provides Lunar.type.micro,
                    LocalContentColor provides if (isError) Lunar.colors.danger else Lunar.colors.textMuted,
                ) { supportingText() }
            }
        }
    }
}
