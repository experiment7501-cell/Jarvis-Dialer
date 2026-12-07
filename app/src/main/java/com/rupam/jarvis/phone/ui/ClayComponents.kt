package com.rupam.jarvis.phone.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.JarvisTheme
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.PlusJakartaSansFamily

/**
 * Clean flat Material 3 tonal surface container for list cards, headers, and settings sections.
 * Uses crisp hairline outlines and zero heavy multi-layer drop shadows.
 */
fun Modifier.sculptedClayCard(
    cornerRadius: Dp = 20.dp,
    surfaceColor: Color? = null,
    borderColor: Color? = null,
    isPressed: Boolean = false
): Modifier = composed {
    val palette = JarvisTheme.colors
    val resolvedSurface = surfaceColor ?: palette.surface
    val resolvedBorder = borderColor ?: palette.border.copy(alpha = if (palette.isDark) 0.72f else 0.85f)
    val shape = RoundedCornerShape(cornerRadius)

    this
        .clip(shape)
        .background(if (isPressed) lerp(resolvedSurface, palette.recessed, 0.45f) else resolvedSurface)
        .border(1.dp, resolvedBorder, shape)
}

/**
 * Clean flat Material 3 tonal input well for search bars, form fields, and audio scrub decks.
 */
fun Modifier.recessedClayWell(
    cornerRadius: Dp = 24.dp
): Modifier = composed {
    val palette = JarvisTheme.colors
    val shape = RoundedCornerShape(cornerRadius)
    this
        .clip(shape)
        .background(palette.recessed)
        .border(1.dp, palette.border.copy(alpha = if (palette.isDark) 0.65f else 0.72f), shape)
}

/**
 * Signature JARVIS "3D Warm Cotton" matte tactile button finish:
 * - Soft grounded ambient elevation that compresses on press
 * - Subtle matte top-to-bottom tonal cotton depth
 * - Precision inner top-edge cotton highlight rim + crisp bottom tactile lip
 * - Works cleanly across Warm Cotton Light, Warm Obsidian Dark, and colored action buttons
 */
private fun Modifier.cotton3DButtonSurface(
    shape: Shape,
    cornerRadius: Dp,
    baseColor: Color,
    borderColor: Color,
    isPressed: Boolean,
    isCircular: Boolean = false
): Modifier = composed {
    val palette = JarvisTheme.colors
    val elevation by animateDpAsState(
        targetValue = if (isPressed) 1.dp else 5.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "cotton_btn_elevation"
    )
    val pressOffsetY by animateDpAsState(
        targetValue = if (isPressed) 1.5.dp else 0.dp,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "cotton_btn_offset_y"
    )

    val topTint = if (palette.isDark) {
        lerp(baseColor, Color.White, if (isPressed) 0.02f else 0.08f)
    } else {
        lerp(baseColor, Color.White, if (isPressed) 0.04f else 0.22f)
    }
    val bottomTint = lerp(baseColor, Color.Black, if (palette.isDark) 0.14f else 0.055f)
    val topRimColor = if (palette.isDark) {
        Color.White.copy(alpha = if (isPressed) 0.06f else 0.14f)
    } else {
        Color.White.copy(alpha = if (isPressed) 0.35f else 0.85f)
    }
    val bottomLipColor = lerp(baseColor, Color.Black, if (palette.isDark) 0.38f else 0.16f)

    this
        .offset(y = pressOffsetY)
        .shadow(
            elevation = elevation,
            shape = shape,
            ambientColor = palette.shadow.copy(alpha = if (palette.isDark) 0.72f else 0.55f),
            spotColor = palette.shadow.copy(alpha = if (palette.isDark) 0.85f else 0.65f)
        )
        .clip(shape)
        .background(
            brush = Brush.verticalGradient(
                colors = if (isPressed) listOf(bottomTint, baseColor) else listOf(topTint, baseColor, bottomTint)
            )
        )
        .drawWithContent {
            drawContent()
            val strokePx = 1.dp.toPx()
            if (isCircular) {
                // Crisp subtle inner matte rim for circular 3D cotton buttons & dial keys
                drawCircle(
                    brush = Brush.verticalGradient(
                        colors = listOf(topRimColor, Color.Transparent, bottomLipColor.copy(alpha = 0.45f))
                    ),
                    radius = (size.minDimension / 2f) - strokePx * 0.6f,
                    style = Stroke(width = strokePx * 1.25f)
                )
            } else {
                val r = cornerRadius.toPx().coerceAtMost(size.minDimension / 2f)
                // Tactile top rim + bottom physical lip
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(topRimColor, Color.Transparent, bottomLipColor.copy(alpha = 0.48f))
                    ),
                    topLeft = Offset(strokePx * 0.5f, strokePx * 0.5f),
                    size = androidx.compose.ui.geometry.Size(
                        width = (size.width - strokePx).coerceAtLeast(0f),
                        height = (size.height - strokePx).coerceAtLeast(0f)
                    ),
                    cornerRadius = CornerRadius(r, r),
                    style = Stroke(width = strokePx * 1.35f)
                )
            }
        }
        .border(0.9.dp, borderColor, shape)
}

/**
 * Clean flat Material 3 Google Phone card surface with native Material ripple when interactive.
 */
@Composable
fun SculptedClayCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    containerColor: Color? = null,
    borderColor: Color? = null,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable BoxScope.() -> Unit
) {
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val clickMod = if (onClick != null) {
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = ripple(),
            role = Role.Button
        ) {
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            onClick()
        }
    } else Modifier

    Box(
        modifier = modifier
            .sculptedClayCard(
                cornerRadius = cornerRadius,
                surfaceColor = containerColor,
                borderColor = borderColor,
                isPressed = isPressed && onClick != null
            )
            .then(clickMod)
            .padding(contentPadding),
        content = content
    )
}

/**
 * Refined 3D Warm Cotton tactile pill button matching JARVIS AI Assistant's signature button feel.
 */
@Composable
fun TactileClayPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    containerColor: Color? = null,
    contentColor: Color? = null,
    borderColor: Color? = null,
    testTag: String? = null
) {
    val palette = JarvisTheme.colors
    val resolvedContainer = containerColor ?: palette.surface
    val resolvedContent = contentColor ?: palette.textPrimary
    val resolvedBorder = borderColor ?: palette.border.copy(alpha = if (palette.isDark) 0.78f else 0.90f)

    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.97f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "cotton_pill_scale"
    )

    val shape = RoundedCornerShape(24.dp)
    val tagMod = if (testTag != null) Modifier.testTag(testTag) else Modifier

    Box(
        modifier = modifier
            .then(tagMod)
            .defaultMinSize(minHeight = 48.dp)
            .scale(scale)
            .cotton3DButtonSurface(
                shape = shape,
                cornerRadius = 24.dp,
                baseColor = resolvedContainer,
                borderColor = resolvedBorder,
                isPressed = isPressed,
                isCircular = false
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = resolvedContent.copy(alpha = 0.22f)),
                role = Role.Button
            ) {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            }
            .padding(horizontal = 16.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = text,
                    tint = resolvedContent,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = text,
                color = resolvedContent,
                fontFamily = PlusJakartaSansFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Refined 3D Warm Cotton circular action button (Dialpad FAB, Call triggers, In-Call circular controls).
 */
@Composable
fun CeramicCircleActionButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    containerColor: Color? = null,
    contentColor: Color? = null,
    borderColor: Color? = null,
    testTag: String? = null
) {
    val palette = JarvisTheme.colors
    val resolvedContainer = containerColor ?: palette.surface
    val resolvedContent = contentColor ?: palette.textPrimary
    val resolvedBorder = borderColor ?: palette.border.copy(alpha = if (palette.isDark) 0.78f else 0.90f)

    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.94f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "cotton_circle_scale"
    )
    val tagMod = if (testTag != null) Modifier.testTag(testTag) else Modifier

    Box(
        modifier = modifier
            .then(tagMod)
            .size(size)
            .scale(scale)
            .cotton3DButtonSurface(
                shape = CircleShape,
                cornerRadius = size / 2,
                baseColor = resolvedContainer,
                borderColor = resolvedBorder,
                isPressed = isPressed,
                isCircular = true
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = resolvedContent.copy(alpha = 0.24f)),
                role = Role.Button
            ) {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = resolvedContent,
            modifier = Modifier.size((size.value * 0.44f).dp)
        )
    }
}

/**
 * Tactile 3D Warm Cotton Circular Dialpad Key (`0-9, *, #`) with adaptive keySize for
 * compact 320dp phones through tablets.
 */
@Composable
fun TactileClayDialKey(
    digit: String,
    letters: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    keySize: Dp = 70.dp,
    onLongClick: (() -> Unit)? = null
) {
    val palette = JarvisTheme.colors
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.94f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "cotton_dial_key_scale"
    )
    val digitSp = (keySize.value * 0.34f).coerceIn(20f, 26f).sp
    val letterSp = (keySize.value * 0.13f).coerceIn(8.5f, 10f).sp

    Box(
        modifier = modifier
            .size(keySize)
            .scale(scale)
            .testTag("dialpad_key_$digit")
            .cotton3DButtonSurface(
                shape = CircleShape,
                cornerRadius = keySize / 2,
                baseColor = palette.surface,
                borderColor = if (isPressed) palette.terracotta.copy(alpha = 0.55f) else palette.border.copy(alpha = 0.86f),
                isPressed = isPressed,
                isCircular = true
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = palette.terracotta.copy(alpha = 0.18f)),
                role = Role.Button
            ) {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = digit,
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = digitSp,
                color = palette.textPrimary
            )
            if (letters.isNotEmpty()) {
                Text(
                    text = letters,
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = letterSp,
                    letterSpacing = 1.sp,
                    color = palette.textSecondary
                )
            }
        }
    }
}

/**
 * Clean flat Material 3 tonal status chip.
 */
@Composable
fun ClayBadgePill(
    text: String,
    backgroundColor: Color,
    textColor: Color,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = backgroundColor,
        border = BorderStroke(0.75.dp, textColor.copy(alpha = 0.14f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = text,
                    tint = textColor,
                    modifier = Modifier.size(13.dp)
                )
            }
            Text(
                text = text,
                color = textColor,
                fontFamily = PlusJakartaSansFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Clean Google Phone style flat tonal contact avatar circle.
 */
@Composable
fun AvatarClayMedallion(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    accentColor: Color? = null
) {
    val palette = JarvisTheme.colors
    val resolvedAccent = accentColor ?: palette.terracotta
    val initials = remember(name) {
        name.trim()
            .split(" ")
            .filter { it.isNotEmpty() }
            .take(2)
            .joinToString("") { it.first().uppercase() }
            .ifEmpty { "#" }
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(resolvedAccent.copy(alpha = if (palette.isDark) 0.22f else 0.14f)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initials,
            color = resolvedAccent,
            fontFamily = PlusJakartaSansFamily,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.35f).sp
        )
    }
}

fun formatDurationSeconds(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    val mins = safe / 60
    val secs = safe % 60
    return String.format("%02d:%02d", mins, secs)
}
