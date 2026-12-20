package com.myassistant.app.ui.lunar

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.em
import com.myassistant.app.ui.universe.UniverseGlyphs
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.paint
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

// The smallest pieces: text, icons, and the soft press light that replaces the ripple.

@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = LocalTextStyle.current,
    literal: Boolean = false,
) = Text(AnnotatedString(text), modifier, color, fontSize, fontWeight, fontFamily, textDecoration, textAlign,
    lineHeight, overflow, softWrap, maxLines, minLines, onTextLayout, style, literal)

@Composable
fun Text(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = LocalTextStyle.current,
    literal: Boolean = false,
) {
    val tint = color.takeOrElse { style.color.takeOrElse { LocalContentColor.current } }
    val merged = style.merge(
        TextStyle(
            color = tint,
            fontSize = fontSize,
            fontWeight = fontWeight,
            fontFamily = fontFamily,
            textDecoration = textDecoration,
            textAlign = textAlign ?: TextAlign.Unspecified,
            lineHeight = lineHeight,
        ),
    )
    val mark = if (Themes.universe && !literal && onTextLayout == null) remember(text) { UniverseGlyphs.match(text.text) } else null
    val display = if (mark == null) text else remember(text, mark) {
        buildAnnotatedString {
            append(text.subSequence(0, mark.start))
            appendInlineContent("space", mark.icon.description)
            append(text.subSequence(mark.end, text.length))
        }
    }
    val icons = if (mark == null) emptyMap() else remember(mark, tint) {
        mapOf("space" to InlineTextContent(Placeholder(1.28.em, 1.28.em, PlaceholderVerticalAlign.TextCenter)) {
            Icon(mark.icon.vector, null, tint = tint)
        })
    }
    BasicText(
        text = display,
        inlineContent = icons,
        modifier = modifier,
        style = merged,
        onTextLayout = onTextLayout,
        overflow = overflow,
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = minLines,
    )
}

private inline fun Color.takeOrElse(block: () -> Color): Color = if (this != Color.Unspecified) this else block()

/** A line icon from [NovaIcons], 24 dp unless the modifier says otherwise. */
@Composable
fun Icon(
    imageVector: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) = Icon(rememberVectorPainter(imageVector), contentDescription, modifier, tint)

@Composable
fun Icon(
    painter: Painter,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    val filter = remember(tint) { if (tint == Color.Unspecified) null else ColorFilter.tint(tint) }
    val described = if (contentDescription != null) {
        Modifier.semantics { this.contentDescription = contentDescription; role = Role.Image }
    } else Modifier
    androidx.compose.foundation.layout.Box(
        modifier.then(Modifier.size(24.dp)).then(described).paint(painter, colorFilter = filter, contentScale = ContentScale.Fit),
    )
}

/** Press feedback: the surface takes a soft wash of moonlight while held, then lets it fade. No ripple. */
object MoonlightIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = MoonlightNode(interactionSource)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = 0x6d6f6f6e
}

private class MoonlightNode(private val source: InteractionSource) : androidx.compose.ui.Modifier.Node(), DrawModifierNode {
    private val light = Animatable(0f)

    override fun onAttach() {
        coroutineScope.launch {
            var held = 0
            source.interactions.collect { i ->
                when (i) {
                    is PressInteraction.Press -> { held++; launch { light.animateTo(1f, tween(90)) } }
                    is PressInteraction.Release, is PressInteraction.Cancel -> {
                        held = (held - 1).coerceAtLeast(0)
                        if (held == 0) launch { light.animateTo(0f, tween(320)) }
                    }
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val a = light.value
        if (a > 0f) drawRect(Lunar.colors.silver.copy(alpha = 0.07f * a))
    }
}
