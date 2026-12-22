package app.liora.feature.settings.copies

import app.liora.core.data.backup.CopyGoneException
import app.liora.core.data.backup.CopyRepository
import app.liora.core.data.backup.EarlierCopy
import app.liora.core.data.backup.ExportFileException
import app.liora.core.data.backup.InvalidBackupException
import app.liora.core.data.backup.NewerBackupException
import app.liora.core.data.sync.SyncSignInNeededException
import app.liora.core.data.sync.SyncUnreachableException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Instant

/** Why a copy can't be read. */
internal enum class CopyProblem { Unreachable, SignInNeeded, Gone, Damaged, NewerApp, FileUnreadable }

/** How going back ended, shown once. */
internal sealed interface GoBackMessage {
    data class WentBack(
        val to: Instant,
        /** Photos that stayed away, as their image is gone. */
        val photosMissing: Int,
    ) : GoBackMessage

    data object Undone : GoBackMessage

    data class Failed(
        val problem: CopyProblem,
    ) : GoBackMessage
}

internal data class GoBackState(
    /** What's being read right now, by the name [GoBackFlow.look] got. */
    val reading: String? = null,
    /** A copy that was read and waits for the user to go back to it. */
    val copy: EarlierCopy? = null,
    /** Going back to [copy] right now. */
    val working: Boolean = false,
    val message: GoBackMessage? = null,
)

/**
 * Looking at an earlier copy, then going back to it, for each screen that offers it. Going back finishes even
 * if the screen closes (see [CopyRepository]); only the message about it is lost then.
 */
internal class GoBackFlow(
    private val copies: CopyRepository,
    private val scope: CoroutineScope,
) {
    private val current = MutableStateFlow(GoBackState())
    val state: StateFlow<GoBackState> = current.asStateFlow()

    /** Reads a copy, called [name] meanwhile; going back to it waits for [goBack]. */
    fun look(
        name: String,
        read: suspend CopyRepository.() -> EarlierCopy?,
    ) {
        if (current.value.reading != null || current.value.copy != null) return
        current.value = GoBackState(reading = name)
        scope.launch {
            current.value =
                orProblem({ GoBackState(copy = copies.read()) }) { problem ->
                    GoBackState(message = GoBackMessage.Failed(problem))
                }
        }
    }

    /** Looks at how things were before going back, to undo it; it's called [BEFORE] while it's read. */
    fun lookBefore() = look(BEFORE) { lookBefore() }

    fun goBack() {
        val copy = current.value.copy ?: return
        if (current.value.working) return
        current.update { it.copy(working = true) }
        scope.launch {
            val message =
                orProblem({
                    val photosMissing = copies.goBack(copy)
                    if (copy.undoes) GoBackMessage.Undone else GoBackMessage.WentBack(copy.madeAt, photosMissing)
                }) { problem -> GoBackMessage.Failed(problem) }
            current.value = GoBackState(message = message)
        }
    }

    /** Leaves everything as it is. */
    fun dismiss() = current.update { if (it.working) it else it.copy(copy = null) }

    fun messageShown() = current.update { it.copy(message = null) }

    companion object {
        const val BEFORE = "before"
    }
}

/** What [block] returns, or [failed] with why it couldn't. */
internal inline fun <T> orProblem(
    block: () -> T,
    failed: (CopyProblem) -> T,
): T =
    try {
        block()
    } catch (_: SyncUnreachableException) {
        failed(CopyProblem.Unreachable)
    } catch (_: SyncSignInNeededException) {
        failed(CopyProblem.SignInNeeded)
    } catch (_: CopyGoneException) {
        failed(CopyProblem.Gone)
    } catch (_: InvalidBackupException) {
        failed(CopyProblem.Damaged)
    } catch (_: NewerBackupException) {
        failed(CopyProblem.NewerApp)
    } catch (_: ExportFileException) {
        failed(CopyProblem.FileUnreadable)
    }
