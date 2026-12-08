package com.pawapava.kotonoha.ui.study

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.pawapava.kotonoha.core.rememberPref
import com.pawapava.kotonoha.study.GlossStore
import com.pawapava.kotonoha.study.StudyPrefs
import com.pawapava.kotonoha.study.lang.AnalyzedLine
import com.pawapava.kotonoha.study.lang.WordGroup
import com.pawapava.kotonoha.ui.theme.LocalStudyColors

/** Script specific glyphs: Japanese text in a Japanese font, not the Chinese variants of the same characters. */
fun localeFor(lang: String): LocaleList? = when (lang) {
    "ja" -> LocaleList("ja-JP")
    "ko" -> LocaleList("ko-KR")
    else -> null
}

private fun tight(size: TextUnit, weight: FontWeight, color: Color, lang: String) = TextStyle(
    fontSize = size,
    fontWeight = weight,
    color = color,
    lineHeight = 1.18.em,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
    localeList = localeFor(lang),
)

/** One subtitle or sentence rendered word by word: furigana on top, the text, romaji below. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FuriganaLine(
    line: AnalyzedLine,
    size: Float = 24f,
    furigana: Boolean = true,
    romaji: Boolean = true,
    center: Boolean = false,
    color: Color = LocalContentColor.current,
    modifier: Modifier = Modifier,
    onTap: ((WordGroup) -> Unit)? = null,
    /** Same as onTap, with the word's bounds in window coordinates. */
    onTapBounds: ((WordGroup, Rect) -> Unit)? = null,
) {
    val glossOn by rememberPref(StudyPrefs.wordGloss, false)
    val cells = remember(line) { line.groups.filter { !it.isSpace } }
    LaunchedEffect(line, glossOn) { if (glossOn) GlossStore.request(cells, line.lang) }
    // Words with furigana carry their meaning under the line, the rest use the free space on top.
    val glossBelow = glossOn && (!furigana || cells.any { g -> g.parts.any { it.ruby != null } && GlossStore.gloss(g, line.lang) != null })
    val density = LocalDensity.current
    val hGap: Dp = with(density) { (size * 0.16f).sp.toDp() }
    val vGap: Dp = with(density) { (size * 0.25f).sp.toDp() }
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(hGap, if (center) Alignment.CenterHorizontally else Alignment.Start),
        verticalArrangement = Arrangement.spacedBy(vGap),
        itemVerticalAlignment = Alignment.Bottom,
    ) {
        for (g in cells) {
            GroupCell(
                group = g, lang = line.lang, size = size, furigana = furigana, romaji = romaji, color = color,
                gloss = if (glossOn) GlossStore.gloss(g, line.lang) else null, reserveBottom = glossBelow,
                onTap = if (g.isWord && (onTap != null || onTapBounds != null)) { bounds ->
                    if (onTapBounds != null) onTapBounds(g, bounds) else onTap?.invoke(g)
                } else null,
            )
        }
    }
}

@Composable
private fun GroupCell(
    group: WordGroup,
    lang: String,
    size: Float,
    furigana: Boolean,
    romaji: Boolean,
    color: Color,
    gloss: String?,
    reserveBottom: Boolean,
    onTap: ((Rect) -> Unit)?,
) {
    val hasRuby = group.parts.any { it.ruby != null }
    val glossOnTop = furigana && !hasRuby && gloss != null
    val holder = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val density = LocalDensity.current
    val glossHeight = with(density) { (size * 0.36f).sp.toDp() }
    val rubySize = (size * StudyPrefs.furiganaRatio).sp
    val tapModifier = if (onTap != null) {
        Modifier
            .onGloballyPositioned { holder[0] = it }
            .clickable(remember { MutableInteractionSource() }, indication = null) {
                onTap(holder[0]?.takeIf { it.isAttached }?.boundsInWindow() ?: Rect.Zero)
            }
    } else Modifier
    Box(tapModifier) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.Bottom) {
                for (p in group.parts) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (furigana) {
                            Text(
                                p.ruby ?: " ",
                                style = tight(rubySize, FontWeight.Normal, color.copy(alpha = if (p.ruby == null) 0f else 0.7f), lang),
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.offset(y = with(density) { (size * 0.05f).sp.toDp() }),
                            )
                        }
                        Text(p.text, style = tight(size.sp, FontWeight.SemiBold, color, lang), softWrap = false)
                    }
                }
            }
            if (romaji) {
                Text(
                    group.romaji.ifEmpty { " " },
                    style = tight((size * StudyPrefs.romajiRatio).sp, FontWeight.Normal, color.copy(alpha = 0.55f), lang),
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (reserveBottom) Spacer(Modifier.height(glossHeight))
        }
        if (gloss != null) {
            // Never wider than the word itself: the font shrinks into the space the word leaves.
            Box(Modifier.matchParentSize()) {
                BasicText(
                    gloss,
                    style = TextStyle(
                        color = LocalStudyColors.current.gloss.copy(alpha = 0.95f), fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center, localeList = localeFor("ru"),
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    autoSize = TextAutoSize.StepBased(minFontSize = (size * 0.34f * 0.66f).sp, maxFontSize = (size * 0.34f).sp),
                    modifier = Modifier
                        .align(if (glossOnTop) Alignment.TopCenter else Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(if (glossOnTop) with(density) { (size * StudyPrefs.furiganaRatio * 1.05f).sp.toDp() } else glossHeight),
                )
            }
        }
    }
}

