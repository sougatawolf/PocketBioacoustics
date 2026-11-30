package com.example.ui.tour

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateRectAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
fun SpotlightTourOverlay(
    tourState: UiTourState,
    registry: TourTargetRegistry,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier
) {
    val currentStep = tourState.currentStep
    if (!tourState.isActive || currentStep == null) return

    BackHandler(enabled = true) {
        if (tourState.isFirstStep) {
            onSkip()
        } else {
            onPrevious()
        }
    }

    val density = LocalDensity.current
    val safeInsets = WindowInsets.safeDrawing
    val topSafePx = safeInsets.getTop(density).toFloat()
    val bottomSafePx = safeInsets.getBottom(density).toFloat()

    val rawTarget = registry.getBounds(currentStep.targetId)
    val spotlightPaddingPx = with(density) { 6.dp.toPx() }
    val paddedTarget = rawTarget?.let { rect ->
        Rect(
            left = rect.left - spotlightPaddingPx,
            top = rect.top - spotlightPaddingPx,
            right = rect.right + spotlightPaddingPx,
            bottom = rect.bottom + spotlightPaddingPx
        )
    }

    val scrimColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.74f)
    val highlightColor = MaterialTheme.colorScheme.tertiary

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures { }
            }
            .testTag("ui_tour_overlay")
    ) {
        val screenWidthPx = with(density) { maxWidth.toPx() }
        val screenHeightPx = with(density) { maxHeight.toPx() }

        val fallbackRect = remember(screenWidthPx, screenHeightPx) {
            Rect(
                left = screenWidthPx * 0.5f,
                top = screenHeightPx * 0.45f,
                right = screenWidthPx * 0.5f,
                bottom = screenHeightPx * 0.45f
            )
        }

        val animatedRect by animateRectAsState(
            targetValue = paddedTarget ?: fallbackRect,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            label = "tour_spotlight_rect"
        )
        val hasTargetBounds = paddedTarget != null

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                }
        ) {
            drawRect(color = scrimColor)

            if (hasTargetBounds && animatedRect.width > 4f && animatedRect.height > 4f) {
                val cornerPx = 18.dp.toPx()
                val clampedLeft = animatedRect.left.coerceIn(0f, size.width)
                val clampedTop = animatedRect.top.coerceIn(0f, size.height)
                val clampedRight = animatedRect.right.coerceIn(clampedLeft, size.width)
                val clampedBottom = animatedRect.bottom.coerceIn(clampedTop, size.height)
                val cutoutSize = Size(
                    width = (clampedRight - clampedLeft).coerceAtLeast(0f),
                    height = (clampedBottom - clampedTop).coerceAtLeast(0f)
                )

                if (cutoutSize.width > 4f && cutoutSize.height > 4f) {
                    drawRoundRect(
                        color = Color.Transparent,
                        topLeft = Offset(clampedLeft, clampedTop),
                        size = cutoutSize,
                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                        blendMode = BlendMode.Clear
                    )
                    drawRoundRect(
                        color = highlightColor,
                        topLeft = Offset(clampedLeft, clampedTop),
                        size = cutoutSize,
                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                        style = Stroke(width = 2.5.dp.toPx())
                    )
                }
            }
        }

        var tooltipHeightPx by remember { mutableIntStateOf(0) }
        val gapPx = with(density) { 12.dp.toPx() }
        val edgeMarginPx = with(density) { 12.dp.toPx() }
        val minY = topSafePx + edgeMarginPx
        val maxY = (screenHeightPx - bottomSafePx - edgeMarginPx - tooltipHeightPx.toFloat())
            .coerceAtLeast(minY)

        val tooltipTopPx = if (!hasTargetBounds || tooltipHeightPx == 0) {
            ((minY + maxY) * 0.5f).coerceIn(minY, maxY)
        } else {
            val spaceBelow = (screenHeightPx - bottomSafePx - edgeMarginPx) - (animatedRect.bottom + gapPx)
            val spaceAbove = (animatedRect.top - gapPx) - (topSafePx + edgeMarginPx)
            val candidateY = when {
                spaceBelow >= tooltipHeightPx -> animatedRect.bottom + gapPx
                spaceAbove >= tooltipHeightPx -> animatedRect.top - gapPx - tooltipHeightPx
                spaceBelow >= spaceAbove -> animatedRect.bottom + gapPx
                else -> animatedRect.top - gapPx - tooltipHeightPx
            }
            candidateY.coerceIn(minY, maxY)
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(x = 0, y = tooltipTopPx.roundToInt()) }
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.TopCenter
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 8.dp,
                shadowElevation = 12.dp,
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)
                ),
                modifier = Modifier
                    .widthIn(max = 380.dp)
                    .fillMaxWidth()
                    .onSizeChanged { size ->
                        tooltipHeightPx = size.height
                    }
                    .testTag("ui_tour_tooltip_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AnimatedContent(
                        targetState = tourState.currentStepIndex to currentStep,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "tour_step_content"
                    ) { (stepIndex, step) ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val (badgeBg, badgeFg) = when (step.tier) {
                                    TourTier.BASIC -> MaterialTheme.colorScheme.tertiaryContainer to
                                        MaterialTheme.colorScheme.onTertiaryContainer
                                    TourTier.INTERMEDIATE -> MaterialTheme.colorScheme.secondaryContainer to
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    TourTier.ADVANCED -> MaterialTheme.colorScheme.primaryContainer to
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = badgeBg
                                ) {
                                    Text(
                                        text = step.tier.label,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = badgeFg,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }

                                Text(
                                    text = "${stepIndex + 1} / ${tourState.totalSteps}",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.testTag("tour_step_counter")
                                )
                            }

                            Text(
                                text = step.title,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            Text(
                                text = step.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(2.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = onSkip,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("tour_skip_button")
                        ) {
                            Text(
                                text = "Skip",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (!tourState.isFirstStep) {
                                FilledTonalIconButton(
                                    onClick = onPrevious,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("tour_back_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                        contentDescription = "Previous step",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            Button(
                                onClick = onNext,
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.tertiary,
                                    contentColor = MaterialTheme.colorScheme.onTertiary
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("tour_next_button")
                            ) {
                                Text(
                                    text = if (tourState.isLastStep) "Done" else "Next",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.SemiBold
                                    )
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = if (tourState.isLastStep) {
                                        Icons.Rounded.Check
                                    } else {
                                        Icons.AutoMirrored.Rounded.ArrowForward
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
