package app.liora.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.liora.core.designsystem.glass.GlassDefaults
import app.liora.core.designsystem.glass.LocalGlassBackdrop
import app.liora.core.designsystem.glass.glass
import app.liora.core.designsystem.icon.LioraIcons
import app.liora.core.designsystem.motion.rememberLioraHaptics
import app.liora.core.designsystem.theme.LioraTheme
import org.jetbrains.compose.resources.painterResource
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/** Where a refresh stands that was asked for by pulling the content down. */
enum class RefreshPhase {
    Idle,
    Working,

    /** It went through: the tick shows for a moment, then the screen goes back to [Idle]. */
    Done,
}

/**
 * Pulling a screen's content down past its top, for [LioraScaffold]. [onRefresh] has to lead to
 * [RefreshPhase.Working] at once, or the drop it hangs from has nothing to wait for. Screen readers hear
 * [workingLabel] and [doneLabel].
 */
@Immutable
data class LioraPullToRefresh(
    val phase: RefreshPhase,
    val workingLabel: String,
    val doneLabel: String,
    val onRefresh: () -> Unit,
) {
    internal val label: String?
        get() =
            when (phase) {
                RefreshPhase.Idle -> null
                RefreshPhase.Working -> workingLabel
                RefreshPhase.Done -> doneLabel
            }
}

/** Lets the content be pulled down, if there's something to pull for: it makes room for the drop as it goes. */
@OptIn(ExperimentalMaterial3Api::class)
internal fun Modifier.pulledDown(
    refresh: LioraPullToRefresh?,
    state: PullToRefreshState,
): Modifier =
    if (refresh == null) {
        this
    } else {
        pullToRefresh(
            isRefreshing = refresh.phase != RefreshPhase.Idle,
            state = state,
            threshold = THRESHOLD.dp,
            onRefresh = refresh.onRefresh,
        ).graphicsLayer { translationY = pulledBy(state.distanceFraction, ROOM.dp.toPx(), BEYOND.dp.toPx()) }
    }

/** How far something has moved that goes [far] until the pull is far enough, and [beyond] with each length more. */
private fun pulledBy(
    pull: Float,
    far: Float,
    beyond: Float,
): Float = pull.coerceAtMost(1f) * far + (pull - 1f).coerceAtLeast(0f) * beyond

/**
 * The drop that comes out from under the top bar as the content is pulled: two arcs grow with the pull,
 * circle while it's working, and close into the same tick a logged set gets. With Liquid Glass it bends
 * what's beneath it, so it belongs in the bar's layer, not in the content.
 *
 * It takes no room: it hangs from where it's placed, reaching up behind the bar until it's pulled out.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RefreshDrop(
    refresh: LioraPullToRefresh,
    state: PullToRefreshState,
    modifier: Modifier = Modifier,
) {
    val visible by remember(state) { derivedStateOf { state.distanceFraction > 0f } }
    if (!visible) return
    val farEnough by remember(state) { derivedStateOf { state.distanceFraction >= 1f } }
    val haptics = rememberLioraHaptics()
    LaunchedEffect(farEnough) { if (farEnough && refresh.phase == RefreshPhase.Idle) haptics.pulledFarEnough() }

    val turn = remember { Animatable(0f) }
    LaunchedEffect(refresh.phase) {
        if (refresh.phase == RefreshPhase.Working) turn.animateTo(turn.value + FULL_TURN, TurnSpec)
    }
    val done = remember { Animatable(0f) }
    LaunchedEffect(refresh.phase) {
        // It keeps its tick while it slips back under the bar.
        if (refresh.phase == RefreshPhase.Done) done.animateTo(1f, PopSpec)
    }

    Box(
        modifier =
            modifier
                .hangingFrom { state.distanceFraction }
                .drawnOut { state.distanceFraction }
                .then(dropSurface())
                .size(DropSize)
                .semantics {
                    refresh.label?.let {
                        contentDescription = it
                        liveRegion = LiveRegionMode.Polite
                    }
                },
        contentAlignment = Alignment.Center,
    ) {
        Arcs(
            grown = { if (refresh.phase == RefreshPhase.Idle) state.distanceFraction.coerceAtMost(1f) else 1f },
            turned = { turn.value },
            closed = { done.value },
        )
        if (refresh.phase == RefreshPhase.Done || done.value > 0f) Tick { done.value }
    }
}

/** Grown to its size by the pull, and drawn out a little while it comes loose or is pulled on past the end. */
private fun Modifier.drawnOut(pulled: () -> Float): Modifier =
    graphicsLayer {
        val pull = pulled()
        val size = lerp(SMALLEST, 1f, pull.coerceAtMost(1f))
        val stretch = if (pull < 1f) (1f - pull) * STRETCH else (pull - 1f).coerceAtMost(1f) * STRETCH / 2
        scaleX = size * (1f - stretch / 2)
        scaleY = size * (1f + stretch)
    }

/** Glass, or without it a solid disc, over a shadow. */
@Composable
private fun dropSurface(): Modifier {
    val glass = LioraTheme.glass
    val shadow = Shadow(radius = 16.dp, color = glass.shadow, offset = DpOffset(0.dp, 4.dp))
    val onShadow = Modifier.dropShadow(CircleShape, shadow)
    return if (glass.enabled) {
        onShadow.glass(LocalGlassBackdrop.current, CircleShape, GlassDefaults.bar())
    } else {
        onShadow.background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
    }
}

/** Two arcs across from each other on a faint ring; [closed] they meet, and the ring gives way to the tick. */
@Composable
private fun Arcs(
    grown: () -> Float,
    turned: () -> Float,
    closed: () -> Float,
) {
    val color = MaterialTheme.colorScheme.primary
    val track = color.copy(alpha = TRACK)
    Box(
        Modifier.size(RingSize).drawBehind {
            val close = closed().coerceIn(0f, 1f)
            val growth = grown()
            // While it circles, the arcs stretch and gather, one breath to a turn.
            val breath = BREATH * sin(turned() * PI.toFloat() / HALF_TURN)
            val sweep = lerp(growth * ARC + breath, HALF_TURN, close)
            val start = turned() + growth * HALF_TURN - QUARTER_TURN - sweep / 2
            drawArc(track, start = 0f, sweep = FULL_TURN)
            drawArc(color, start = start, sweep = sweep)
            drawArc(color, start = start + HALF_TURN, sweep = sweep)
        },
    )
}

private fun DrawScope.drawArc(
    color: Color,
    start: Float,
    sweep: Float,
) {
    val width = STROKE.dp.toPx()
    drawArc(
        color = color,
        startAngle = start,
        sweepAngle = sweep,
        useCenter = false,
        topLeft = Offset(width / 2, width / 2),
        size = Size(size.width - width, size.height - width),
        style = Stroke(width, cap = StrokeCap.Round),
    )
}

/** As when a set is ticked off: the circle fills with a pop, and the tick springs up inside it. */
@Composable
private fun Tick(popped: () -> Float) {
    val color = LioraTheme.colors.completed
    Box(
        modifier =
            Modifier
                .size(RingSize)
                .graphicsLayer {
                    scaleX = popped()
                    scaleY = popped()
                }.background(color, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(LioraIcons.Check),
            contentDescription = null,
            tint = LioraTheme.colors.onCompleted,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** Takes no height, and sits above its place until it's [pulled] out below it. */
private fun Modifier.hangingFrom(pulled: () -> Float): Modifier =
    layout { measurable, constraints ->
        val drop = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(drop.width, 0) {
            // Placed, not only drawn, elsewhere: the glass bends what's beneath the place it's at.
            val moved = pulledBy(pulled(), drop.height + REST.dp.toPx(), BEYOND.dp.toPx())
            drop.place(0, (moved - drop.height).roundToInt())
        }
    }

private val DropSize = 48.dp
private val RingSize = 28.dp

/** How far below the bar the drop hangs once it's out, and the room the content makes for it there. */
private const val REST = 6
private const val ROOM = 58

/** How far it's pulled, at half the finger's pace, and how much further both go with each length more. */
private const val THRESHOLD = 64
private const val BEYOND = 24

private const val SMALLEST = 0.4f
private const val STRETCH = 0.3f
private const val STROKE = 3f
private const val TRACK = 0.16f

private const val FULL_TURN = 360f
private const val HALF_TURN = 180f
private const val QUARTER_TURN = 90f

/** How long each arc is once the pull is far enough, and how much that changes while it circles. */
private const val ARC = 112f
private const val BREATH = 36f

private val TurnSpec = infiniteRepeatable<Float>(tween(durationMillis = 1100, easing = LinearEasing))
private val PopSpec = spring<Float>(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium)
