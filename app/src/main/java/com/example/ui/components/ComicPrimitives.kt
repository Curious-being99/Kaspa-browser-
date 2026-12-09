package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.ComicInkOutline
import com.example.ui.theme.ComicInkRim
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.SpaceGroteskFamily
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.TextPrimary
import kotlin.math.roundToInt

/**
 * Draws a crisp unblurred solid comic hard-shadow underneath a rounded rectangle container.
 * Gives every card, omnibox, and badge genuine inked comic-panel depth instead of blurry generic shadows.
 */
fun Modifier.comicPanelShadow(
    cornerRadius: Dp = 16.dp,
    offsetX: Dp = 3.dp,
    offsetY: Dp = 3.dp,
    shadowColor: Color = ComicInkOutline
): Modifier = drawBehind {
    val radiusPx = cornerRadius.toPx()
    drawRoundRect(
        color = shadowColor,
        topLeft = Offset(offsetX.toPx(), offsetY.toPx()),
        size = Size(size.width, size.height),
        cornerRadius = CornerRadius(radiusPx, radiusPx)
    )
}

/**
 * Cel-Shaded Comic-Ink Panel Card:
 * - Solid hard-edge drop shadow behind the panel
 * - Crisp 1.75dp–2dp dark ink border + subtle cel-highlight top accent
 * - Optional tactile spring press-down into its ink shadow when clickable
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ComicPanelCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    containerColor: Color = SurfaceCard,
    borderColor: Color = ComicInkRim,
    shadowColor: Color = ComicInkOutline,
    cornerRadius: Dp = 16.dp,
    borderWidth: Dp = 1.75.dp,
    shadowOffset: Dp = 3.dp,
    accentStripeColor: Color? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val animatedShift by animateDpAsState(
        targetValue = if (isPressed && onClick != null) shadowOffset * 0.7f else 0.dp,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "comic_panel_press"
    )
    val shape: Shape = RoundedCornerShape(cornerRadius)

    Box(
        modifier = modifier
            .padding(end = shadowOffset, bottom = shadowOffset),
        propagateMinConstraints = true
    ) {
        // Hard unblurred ink offset shadow
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset {
                    val px = shadowOffset.toPx().roundToInt()
                    IntOffset(px, px)
                }
                .clip(shape)
                .background(shadowColor)
        )

        val clickModifier = when {
            onClick != null && onLongClick != null -> Modifier.combinedClickable(
                interactionSource = interactionSource,
                indication = ripple(),
                onClick = onClick,
                onLongClick = onLongClick
            )
            onClick != null -> Modifier.clickable(
                interactionSource = interactionSource,
                indication = ripple(),
                onClick = onClick
            )
            else -> Modifier
        }

        Box(
            modifier = Modifier
                .offset {
                    val px = animatedShift.toPx().roundToInt()
                    IntOffset(px, px)
                }
                .clip(shape)
                .background(containerColor)
                .border(borderWidth, borderColor, shape)
                .then(
                    if (accentStripeColor != null) {
                        Modifier.drawBehind {
                            drawRect(
                                color = accentStripeColor,
                                topLeft = Offset.Zero,
                                size = Size(size.width, 3.dp.toPx())
                            )
                        }
                    } else {
                        Modifier
                    }
                )
                .then(clickModifier),
            content = content
        )
    }
}

/**
 * Tactile Comic Press Button:
 * Physically shifts down (+2dp X/Y) into its solid dark ink shadow when pressed.
 * Honors 48dp minimum interactive touch target compliance.
 */
@Composable
fun ComicPressButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = ElectricCyan,
    contentColor: Color = ComicInkOutline,
    borderColor: Color = ComicInkOutline,
    shadowColor: Color = ComicInkOutline,
    cornerRadius: Dp = 14.dp,
    shadowOffset: Dp = 3.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val shift by animateDpAsState(
        targetValue = if (isPressed && enabled) shadowOffset * 0.75f else 0.dp,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "comic_btn_press"
    )
    val shape = RoundedCornerShape(cornerRadius)
    val effectiveContainer = if (enabled) containerColor else containerColor.copy(alpha = 0.38f)
    val effectiveContent = if (enabled) contentColor else contentColor.copy(alpha = 0.55f)

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .padding(end = shadowOffset, bottom = shadowOffset),
        propagateMinConstraints = true
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset {
                    val px = shadowOffset.toPx().roundToInt()
                    IntOffset(px, px)
                }
                .clip(shape)
                .background(if (enabled) shadowColor else shadowColor.copy(alpha = 0.35f))
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .defaultMinSize(minHeight = 42.dp)
                .offset {
                    val px = shift.toPx().roundToInt()
                    IntOffset(px, px)
                }
                .clip(shape)
                .background(effectiveContainer)
                .border(1.8.dp, borderColor, shape)
                .clickable(
                    enabled = enabled,
                    interactionSource = interactionSource,
                    indication = ripple(),
                    onClick = onClick
                )
                .padding(contentPadding),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center
        ) {
            CompositionLocalProvider(LocalContentColor provides effectiveContent) {
                content()
            }
        }
    }
}

/**
 * Compact Tactile Comic Icon Tile (48dp accessible hit area or sleek toolbar button with ink outline & shadow).
 */
@Composable
fun ComicIconBadgeButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = SurfaceCard,
    borderColor: Color = ComicInkRim,
    shadowColor: Color = ComicInkOutline,
    cornerRadius: Dp = 11.dp,
    sizeDp: Dp = 36.dp,
    shadowOffset: Dp = 2.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val shift by animateDpAsState(
        targetValue = if (isPressed) shadowOffset * 0.8f else 0.dp,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "comic_icon_press"
    )
    val shape = RoundedCornerShape(cornerRadius)

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = sizeDp, minHeight = sizeDp)
            .padding(end = shadowOffset, bottom = shadowOffset),
        contentAlignment = Alignment.Center
    ) {
        Box(modifier = Modifier.size(sizeDp)) {
            Box(
                modifier = Modifier
                    .size(sizeDp)
                    .offset {
                        val px = shadowOffset.toPx().roundToInt()
                        IntOffset(px, px)
                    }
                    .clip(shape)
                    .background(shadowColor)
            )
            Box(
                modifier = Modifier
                    .size(sizeDp)
                    .offset {
                        val px = shift.toPx().roundToInt()
                        IntOffset(px, px)
                    }
                    .clip(shape)
                    .background(containerColor)
                    .border(1.6.dp, borderColor, shape)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = ripple(),
                        onClick = onClick
                    ),
                contentAlignment = Alignment.Center,
                content = content
            )
        }
    }
}

/**
 * Bold graphic comic sticker badge pill for status tags, networks, and categories.
 */
@Composable
fun ComicStickerBadge(
    text: String,
    accentColor: Color = ElectricCyan,
    containerColor: Color = SurfaceCard,
    textColor: Color = TextPrimary,
    useMonospace: Boolean = true,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(8.dp)
    Surface(
        shape = shape,
        color = containerColor,
        border = androidx.compose.foundation.BorderStroke(1.4.dp, accentColor),
        modifier = modifier
            .padding(end = 2.dp, bottom = 2.dp)
            .comicPanelShadow(
                cornerRadius = 8.dp,
                offsetX = 2.dp,
                offsetY = 2.dp,
                shadowColor = ComicInkOutline
            )
    ) {
        Text(
            text = text,
            fontFamily = if (useMonospace) JetBrainsMonoFamily else SpaceGroteskFamily,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp,
            color = textColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}
