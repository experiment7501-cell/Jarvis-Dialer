package com.rupam.jarvis.phone.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Spring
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.JarvisTerracotta
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.PlusJakartaSansFamily
import com.example.ui.theme.SculptedClayBorder
import com.example.ui.theme.SculptedClayHighlight
import com.example.ui.theme.SculptedClayShadow
import com.example.ui.theme.SculptedClaySurface
import com.example.ui.theme.WarmCottonDeepWell
import com.example.ui.theme.WarmCottonRecessed
import com.example.ui.theme.WarmSlateCharcoal
import com.example.ui.theme.WarmUmberSecondary

/**
 * Refined multi-layered "Sculpted 3D Clay" surface modifier.
 * Uses soft ambient shadow passes + subtle directional top-left ceramic specular rim
 * so cards feel softly molded rather than harshly outlined.
 */
fun Modifier.sculptedClayCard(
    cornerRadius: Dp = 24.dp,
    surfaceColor: Color = SculptedClaySurface,
    borderColor: Color = SculptedClayBorder.copy(alpha = 0.72f),
    isPressed: Boolean = false
): Modifier = this
    .drawBehind {
        val r = cornerRadius.toPx()
        val spread = if (isPressed) 1.5.dp.toPx() else 5.dp.toPx()
        // Outer soft ambient warm shadow
        drawRoundRect(
            color = SculptedClayShadow.copy(alpha = if (isPressed) 0.16f else 0.24f),
            topLeft = Offset(spread * 0.75f, spread * 1.15f),
            size = Size(size.width + spread * 0.3f, size.height + spread * 0.3f),
            cornerRadius = CornerRadius(r + 2f, r + 2f)
        )
        // Tight contact shadow
        drawRoundRect(
            color = SculptedClayShadow.copy(alpha = if (isPressed) 0.22f else 0.34f),
            topLeft = Offset(spread * 0.38f, spread * 0.58f),
            size = size,
            cornerRadius = CornerRadius(r, r)
        )
        // Soft top-left warm ceramic specular lift
        drawRoundRect(
            color = SculptedClayHighlight.copy(alpha = if (isPressed) 0.45f else 0.88f),
            topLeft = Offset(-spread * 0.42f, -spread * 0.42f),
            size = size,
            cornerRadius = CornerRadius(r, r)
        )
    }
    .clip(RoundedCornerShape(cornerRadius))
    .background(
        brush = Brush.verticalGradient(
            colors = listOf(
                surfaceColor,
                surfaceColor.copy(alpha = 0.96f)
            )
        )
    )
    .border(0.85.dp, borderColor, RoundedCornerShape(cornerRadius))

/**
 * Recessed Warm Cotton well for search bars, audio scrub decks, and form inputs.
 */
fun Modifier.recessedClayWell(
    cornerRadius: Dp = 22.dp
): Modifier = this
    .clip(RoundedCornerShape(cornerRadius))
    .background(
        brush = Brush.verticalGradient(
            colors = listOf(
                WarmCottonDeepWell.copy(alpha = 0.72f),
                WarmCottonRecessed.copy(alpha = 0.95f)
            )
        )
    )
    .border(0.9.dp, SculptedClayHighlight.copy(alpha = 0.85f), RoundedCornerShape(cornerRadius))

@Composable
fun SculptedClayCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    containerColor: Color = SculptedClaySurface,
    borderColor: Color = SculptedClayBorder.copy(alpha = 0.72f),
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable BoxScope.() -> Unit
) {
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && onClick != null) 0.975f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "clay_card_scale"
    )

    val clickMod = if (onClick != null) {
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = null,
            role = Role.Button
        ) {
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            onClick()
        }
    } else Modifier

    Box(
        modifier = modifier
            .scale(scale)
            .sculptedClayCard(
                cornerRadius = cornerRadius,
                surfaceColor = containerColor,
                borderColor = borderColor,
                isPressed = isPressed
            )
            .then(clickMod)
            .padding(contentPadding),
        content = content
    )
}

@Composable
fun TactileClayPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    containerColor: Color = SculptedClaySurface,
    contentColor: Color = WarmSlateCharcoal,
    borderColor: Color = SculptedClayBorder.copy(alpha = 0.75f),
    testTag: String? = null
) {
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.95f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "pill_button_scale"
    )

    val tagMod = if (testTag != null) Modifier.testTag(testTag) else Modifier

    Box(
        modifier = modifier
            .then(tagMod)
            .defaultMinSize(minHeight = 48.dp)
            .scale(scale)
            .sculptedClayCard(
                cornerRadius = 24.dp,
                surfaceColor = containerColor,
                borderColor = borderColor,
                isPressed = isPressed
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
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
                    tint = contentColor,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = text,
                color = contentColor,
                fontFamily = PlusJakartaSansFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun CeramicCircleActionButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    containerColor: Color = SculptedClaySurface,
    contentColor: Color = WarmSlateCharcoal,
    borderColor: Color = SculptedClayBorder.copy(alpha = 0.7f),
    testTag: String? = null
) {
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.92f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "circle_btn_scale"
    )
    val tagMod = if (testTag != null) Modifier.testTag(testTag) else Modifier

    Box(
        modifier = modifier
            .then(tagMod)
            .size(size)
            .scale(scale)
            .sculptedClayCard(
                cornerRadius = size / 2,
                surfaceColor = containerColor,
                borderColor = borderColor,
                isPressed = isPressed
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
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
            tint = contentColor,
            modifier = Modifier.size((size.value * 0.45f).dp)
        )
    }
}

/**
 * Tactile 3D Clay Circular Dialpad Key (`0-9, *, #`) that smoothly depresses on tap
 * with subtle radial ceramic sheen and haptic response.
 */
@Composable
fun TactileClayDialKey(
    digit: String,
    letters: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.92f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "dial_key_scale"
    )

    Box(
        modifier = modifier
            .size(72.dp)
            .scale(scale)
            .testTag("dialpad_key_$digit")
            .drawBehind {
                val radius = size.minDimension / 2f
                val spread = if (isPressed) 1.dp.toPx() else 4.dp.toPx()
                drawCircle(
                    color = SculptedClayShadow.copy(alpha = if (isPressed) 0.22f else 0.36f),
                    radius = radius,
                    center = center + Offset(spread * 0.65f, spread * 0.9f)
                )
                drawCircle(
                    color = SculptedClayHighlight.copy(alpha = 0.92f),
                    radius = radius,
                    center = center - Offset(spread * 0.48f, spread * 0.48f)
                )
            }
            .clip(CircleShape)
            .background(
                brush = Brush.verticalGradient(
                    colors = if (isPressed) {
                        listOf(WarmCottonRecessed, SculptedClaySurface)
                    } else {
                        listOf(SculptedClayHighlight, SculptedClaySurface)
                    }
                )
            )
            .border(
                width = 0.9.dp,
                color = if (isPressed) JarvisTerracotta.copy(alpha = 0.45f) else SculptedClayBorder.copy(alpha = 0.75f),
                shape = CircleShape
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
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
                fontSize = 24.sp,
                color = WarmSlateCharcoal
            )
            if (letters.isNotEmpty()) {
                Text(
                    text = letters,
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 9.5.sp,
                    letterSpacing = 1.1.sp,
                    color = WarmUmberSecondary
                )
            }
        }
    }
}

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
        border = BorderStroke(0.75.dp, textColor.copy(alpha = 0.16f))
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

@Composable
fun AvatarClayMedallion(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    accentColor: Color = JarvisTerracotta
) {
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
            .background(
                brush = Brush.linearGradient(
                    colors = listOf(
                        accentColor.copy(alpha = 0.18f),
                        accentColor.copy(alpha = 0.09f)
                    )
                )
            )
            .border(1.dp, accentColor.copy(alpha = 0.28f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initials,
            color = accentColor,
            fontFamily = PlusJakartaSansFamily,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.34f).sp
        )
    }
}

fun formatDurationSeconds(seconds: Int): String {
    val mins = seconds / 60
    val secs = seconds % 60
    return String.format("%02d:%02d", mins, secs)
}
