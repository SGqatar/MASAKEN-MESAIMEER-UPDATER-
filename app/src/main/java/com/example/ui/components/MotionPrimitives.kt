package com.example.ui.components

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalReducedMotion
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private val pressScaleSpringSpec = spring<Float>(
    dampingRatio = Spring.DampingRatioMediumBouncy,
    stiffness = Spring.StiffnessMedium
)

private class SpringPressScaleNode(
    var interactionSource: MutableInteractionSource,
    var pressedScale: Float
) : Modifier.Node(), LayoutModifierNode, CompositionLocalConsumerModifierNode {
    private var scaleAnim: Animatable<Float, *>? = null
    private var currentScale by mutableFloatStateOf(1f)
    private var collectJob: Job? = null
    private var animJob: Job? = null

    override fun onAttach() {
        startCollecting()
    }

    override fun onDetach() {
        collectJob?.cancel()
        collectJob = null
        animJob?.cancel()
        animJob = null
    }

    fun update(interactionSource: MutableInteractionSource, pressedScale: Float) {
        this.pressedScale = pressedScale
        if (this.interactionSource != interactionSource) {
            this.interactionSource = interactionSource
            if (isAttached) {
                startCollecting()
            }
        }
    }

    private fun startCollecting() {
        collectJob?.cancel()
        collectJob = coroutineScope.launch {
            var activePresses = 0
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        activePresses += 1
                        if (activePresses == 1) {
                            animateToTarget(pressedScale)
                        }
                    }
                    is PressInteraction.Release,
                    is PressInteraction.Cancel -> {
                        activePresses = (activePresses - 1).coerceAtLeast(0)
                        if (activePresses == 0) {
                            animateToTarget(1f)
                        }
                    }
                }
            }
        }
    }

    private fun animateToTarget(target: Float) {
        val reducedMotion = currentValueOf(LocalReducedMotion)
        if (reducedMotion) {
            animJob?.cancel()
            currentScale = 1f
            return
        }
        val anim = scaleAnim ?: Animatable(1f).also { scaleAnim = it }
        animJob?.cancel()
        animJob = coroutineScope.launch {
            anim.animateTo(targetValue = target, animationSpec = pressScaleSpringSpec) {
                currentScale = value
            }
        }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            val scale = currentScale
            if (scale == 1f) {
                placeable.place(0, 0)
            } else {
                placeable.placeWithLayer(0, 0) {
                    scaleX = scale
                    scaleY = scale
                }
            }
        }
    }
}

private data class SpringPressScaleElement(
    val interactionSource: MutableInteractionSource,
    val pressedScale: Float
) : ModifierNodeElement<SpringPressScaleNode>() {
    override fun create(): SpringPressScaleNode =
        SpringPressScaleNode(interactionSource, pressedScale)

    override fun update(node: SpringPressScaleNode) {
        node.update(interactionSource, pressedScale)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "springPressScale"
        properties["pressedScale"] = pressedScale
    }
}

/**
 * Applies a responsive spring-physics scale effect on button/card presses,
 * automatically bypassing scaling when system reduced-motion is enabled.
 */
fun Modifier.springPressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.94f
): Modifier = this then SpringPressScaleElement(interactionSource, pressedScale)

@Composable
fun SpringButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = colors,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
        modifier = modifier.springPressScale(interactionSource, pressedScale = 0.94f),
        content = content
    )
}

@Composable
fun SpringOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    border: BorderStroke? = ButtonDefaults.outlinedButtonBorder(enabled),
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        border = border,
        colors = colors,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
        modifier = modifier.springPressScale(interactionSource, pressedScale = 0.95f),
        content = content
    )
}

@Composable
fun SpringFloatingActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = FloatingActionButtonDefaults.shape,
    containerColor: Color = FloatingActionButtonDefaults.containerColor,
    contentColor: Color = Color.Unspecified,
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    FloatingActionButton(
        onClick = onClick,
        shape = shape,
        containerColor = containerColor,
        contentColor = contentColor,
        interactionSource = interactionSource,
        modifier = modifier.springPressScale(interactionSource, pressedScale = 0.91f),
        content = content
    )
}

/**
 * Smooth placement-only animation container for LazyColumn rows.
 * Avoids per-row Animatable + LaunchedEffect churn during fast scrolling while keeping
 * snappy reordering/insertion animations when reduced motion is off.
 */
@Composable
fun LazyItemScope.SpringListItemContainer(
    itemKey: Any,
    index: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val reducedMotion = LocalReducedMotion.current
    val placementModifier = if (reducedMotion) {
        modifier
    } else {
        modifier.animateItem(
            fadeInSpec = null,
            placementSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow
            ),
            fadeOutSpec = null
        )
    }

    Box(modifier = placementModifier) {
        content()
    }
}

private val screenSpringOffsetSpec = spring<IntOffset>(
    dampingRatio = Spring.DampingRatioLowBouncy,
    stiffness = Spring.StiffnessMediumLow
)

private val screenSpringFloatSpec = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = Spring.StiffnessMediumLow
)

fun opsScreenEnterTransition(forward: Boolean, reducedMotion: Boolean): EnterTransition {
    if (reducedMotion) return EnterTransition.None
    val sign = if (forward) 1 else -1
    return slideInHorizontally(
        animationSpec = screenSpringOffsetSpec,
        initialOffsetX = { fullWidth -> sign * (fullWidth / 4) }
    ) + scaleIn(
        initialScale = 0.96f,
        animationSpec = screenSpringFloatSpec
    ) + fadeIn(animationSpec = tween(180))
}

fun opsScreenExitTransition(forward: Boolean, reducedMotion: Boolean): ExitTransition {
    if (reducedMotion) return ExitTransition.None
    val sign = if (forward) -1 else 1
    return slideOutHorizontally(
        animationSpec = screenSpringOffsetSpec,
        targetOffsetX = { fullWidth -> sign * (fullWidth / 5) }
    ) + scaleOut(
        targetScale = 0.97f,
        animationSpec = screenSpringFloatSpec
    ) + fadeOut(animationSpec = tween(150))
}
