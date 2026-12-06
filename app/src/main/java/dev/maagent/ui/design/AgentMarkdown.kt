package dev.maagent.ui.design

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection

/** Renders native text semantics in the surrounding locale; never opens links or loads assets. */
@Composable
fun AgentMarkdown(markdown: String, modifier: Modifier = Modifier) {
    val document = remember(markdown) { MarkdownDocument.parse(markdown) }
    val type = MaterialTheme.typography
    val colors = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(AgentSpacing.item)) {
        for (block in document.blocks) {
            when (block) {
                is MarkdownDocument.Block.Heading -> Text(
                    annotated(block.spans),
                    modifier = Modifier.semantics { heading() },
                    style = when (block.level) {
                        1 -> type.headlineSmall
                        2 -> type.titleLarge
                        3 -> type.titleMedium
                        else -> type.titleSmall
                    },
                )
                is MarkdownDocument.Block.Paragraph -> Text(annotated(block.spans), style = type.bodyLarge)
                is MarkdownDocument.Block.Quote -> Surface(
                    shape = MaterialTheme.shapes.small,
                    color = colors.secondaryContainer,
                    contentColor = colors.onSecondaryContainer,
                ) {
                    Text(annotated(block.spans), Modifier.fillMaxWidth().padding(AgentSpacing.group),
                        style = type.bodyLarge.copy(fontStyle = FontStyle.Italic))
                }
                is MarkdownDocument.Block.ListItem -> Row(
                    modifier = Modifier.semantics(mergeDescendants = true) {},
                    horizontalArrangement = Arrangement.spacedBy(AgentSpacing.item),
                ) {
                    Text(block.marker, style = type.labelLarge, color = colors.primary)
                    Text(annotated(block.spans), modifier = Modifier.weight(1f), style = type.bodyLarge)
                }
                is MarkdownDocument.Block.Code -> Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = colors.surfaceContainerHighest,
                    contentColor = colors.onSurface,
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(AgentSpacing.group)) {
                            Text(block.text, style = type.bodyMedium.copy(
                                fontFamily = FontFamily.Monospace,
                                textDirection = TextDirection.Ltr,
                            ), softWrap = false)
                        }
                    }
                }
                MarkdownDocument.Block.Rule -> HorizontalDivider(color = colors.outlineVariant)
            }
        }
        if (document.truncated) Text("…", style = type.bodyMedium, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun annotated(spans: List<MarkdownDocument.Span>): androidx.compose.ui.text.AnnotatedString {
    val codeBackground = MaterialTheme.colorScheme.surfaceContainerHighest
    val codeForeground = MaterialTheme.colorScheme.onSurface
    return remember(spans, codeBackground, codeForeground) {
        buildAnnotatedString {
            for (span in spans) {
                val style = when (span.role) {
                    MarkdownDocument.Role.Plain -> null
                    MarkdownDocument.Role.Bold -> SpanStyle(fontWeight = FontWeight.Bold)
                    MarkdownDocument.Role.Italic -> SpanStyle(fontStyle = FontStyle.Italic)
                    MarkdownDocument.Role.Strike -> SpanStyle(textDecoration = TextDecoration.LineThrough)
                    MarkdownDocument.Role.Code -> SpanStyle(
                        fontFamily = FontFamily.Monospace, background = codeBackground, color = codeForeground,
                    )
                }
                if (style == null) append(span.text) else withStyle(style) { append(span.text) }
            }
        }
    }
}
