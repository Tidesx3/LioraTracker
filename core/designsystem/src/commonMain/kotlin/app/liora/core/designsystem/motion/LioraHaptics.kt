package app.liora.core.designsystem.motion

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

/**
 * The haptics Liora plays, named by what happened rather than how it feels, so the same moment always
 * feels the same. They follow the system's touch feedback setting.
 */
@Stable
class LioraHaptics internal constructor(
    private val feedback: HapticFeedback,
    private val scope: CoroutineScope,
) {
    /** A set ticked off: one crisp tick. */
    fun setLogged() = feedback.performHapticFeedback(HapticFeedbackType.Confirm)

    /** A set that couldn't be ticked off, as a value is missing. */
    fun rejected() = feedback.performHapticFeedback(HapticFeedbackType.Reject)

    /** The tab bar's drop, dragged by the finger, comes over another tab: a light tick. */
    fun tabCrossed() = feedback.performHapticFeedback(HapticFeedbackType.SegmentTick)

    /** The content is pulled down far enough: letting go now refreshes. */
    fun pulledFarEnough() = feedback.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)

    /** A personal record: a heavier double beat, after the set's own tick. */
    fun record() {
        scope.launch {
            delay(RECORD_DELAY)
            feedback.performHapticFeedback(HapticFeedbackType.LongPress)
            delay(RECORD_BEAT)
            feedback.performHapticFeedback(HapticFeedbackType.Confirm)
        }
    }

    /** A step up earned: light ticks rising to a firm one after the set's own, lighter than a record's beat. */
    fun stepEarned() {
        scope.launch {
            delay(RECORD_DELAY)
            feedback.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
            delay(STEP_BEAT)
            feedback.performHapticFeedback(HapticFeedbackType.SegmentTick)
            delay(STEP_BEAT)
            feedback.performHapticFeedback(HapticFeedbackType.Confirm)
        }
    }
}

@Composable
fun rememberLioraHaptics(): LioraHaptics {
    val feedback = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    return remember(feedback, scope) { LioraHaptics(feedback, scope) }
}

/** Far enough from the set's tick that the record reads as a beat of its own. */
private val RECORD_DELAY = 120.milliseconds
private val RECORD_BEAT = 90.milliseconds

/** Close together, so the three read as one rising gesture. */
private val STEP_BEAT = 70.milliseconds
