package app.liora.feature.settings.sync

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.liora.core.designsystem.component.EmptyState
import app.liora.core.designsystem.component.LioraButton
import app.liora.core.designsystem.component.LioraCard
import app.liora.core.designsystem.component.LioraTextField
import app.liora.core.designsystem.component.LioraTonalButton
import app.liora.core.designsystem.icon.LioraIcons
import app.liora.core.designsystem.illustration.Illustration
import app.liora.core.designsystem.layout.readableWidth
import app.liora.feature.settings.resources.Res
import app.liora.feature.settings.resources.sync_server_address
import app.liora.feature.settings.resources.sync_server_allow
import app.liora.feature.settings.resources.sync_server_code
import app.liora.feature.settings.resources.sync_server_connect
import app.liora.feature.settings.resources.sync_server_connecting
import app.liora.feature.settings.resources.sync_server_guide
import app.liora.feature.settings.resources.sync_server_not_allowed
import app.liora.feature.settings.resources.sync_server_off_body
import app.liora.feature.settings.resources.sync_server_off_title
import app.liora.feature.settings.resources.sync_server_problem_address
import app.liora.feature.settings.resources.sync_server_problem_code
import app.liora.feature.settings.resources.sync_server_problem_https
import app.liora.feature.settings.resources.sync_server_problem_scan
import app.liora.feature.settings.resources.sync_server_problem_scanner
import app.liora.feature.settings.resources.sync_server_problem_unreachable
import app.liora.feature.settings.resources.sync_server_scan
import app.liora.feature.settings.resources.sync_server_type
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** The address and code typed so far, or scanned. */
internal data class ConnectEntry(
    val address: String,
    val code: String,
)

/**
 * What the server is, and the two ways to connect: scanning the code on its page, or typing it. It scrolls under the
 * bars, whose room is [bars].
 */
@Composable
internal fun ServerConnect(
    state: ConnectState,
    entry: ConnectEntry,
    actions: ServerActions,
    bars: PaddingValues,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .imePadding()
                .readableWidth()
                .verticalScroll(rememberScrollState())
                .padding(bars)
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        EmptyState(
            illustration = Illustration.Server,
            title = stringResource(Res.string.sync_server_off_title),
            body = stringResource(Res.string.sync_server_off_body),
            action = {
                LioraButton(onClick = actions.onScan, enabled = !state.connecting) {
                    Icon(
                        painterResource(LioraIcons.ScanCode),
                        contentDescription = null,
                        modifier = Modifier.padding(end = 8.dp).size(20.dp),
                    )
                    Text(stringResource(Res.string.sync_server_scan))
                }
            },
        )
        state.problem?.let { problem ->
            ProblemCard(stringResource(problem.text()), serious = true) {
                if (problem == ConnectProblem.NotAllowed) {
                    LioraButton(onClick = actions.onAllow) { Text(stringResource(Res.string.sync_server_allow)) }
                }
            }
        }
        Typing(state.connecting, entry, onEntry = actions.onEntry, onConnect = actions.onConnect)
        val links = LocalUriHandler.current
        TextButton(
            onClick = {
                try {
                    links.openUri(GUIDE)
                } catch (_: IllegalArgumentException) {
                    // No browser on this phone: the guide is in the repository, for whoever sets the server up.
                }
            },
        ) { Text(stringResource(Res.string.sync_server_guide)) }
    }
}

@Composable
private fun Typing(
    connecting: Boolean,
    entry: ConnectEntry,
    onEntry: (ConnectEntry) -> Unit,
    onConnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = LocalFocusManager.current
    val ready = !connecting && entry.address.isNotBlank() && entry.code.isNotBlank()

    fun go() {
        // The keyboard goes, so it doesn't hide what the server says.
        focus.clearFocus()
        onConnect()
    }
    LioraCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(Res.string.sync_server_type), style = MaterialTheme.typography.titleMedium)
            LioraTextField(
                value = entry.address,
                onValueChange = { onEntry(entry.copy(address = it)) },
                label = { Text(stringResource(Res.string.sync_server_address)) },
                placeholder = { Text(ADDRESS_LIKE) },
                singleLine = true,
                keyboardOptions =
                    KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next,
                    ),
                modifier = Modifier.fillMaxWidth(),
            )
            LioraTextField(
                value = entry.code,
                onValueChange = { onEntry(entry.copy(code = it)) },
                label = { Text(stringResource(Res.string.sync_server_code)) },
                placeholder = { Text(CODE_LIKE) },
                singleLine = true,
                keyboardOptions =
                    KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Ascii,
                        imeAction = ImeAction.Done,
                    ),
                keyboardActions = KeyboardActions(onDone = { if (ready) go() }),
                modifier = Modifier.fillMaxWidth(),
            )
            LioraTonalButton(
                onClick = ::go,
                enabled = ready,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    stringResource(
                        if (connecting) Res.string.sync_server_connecting else Res.string.sync_server_connect,
                    ),
                )
            }
        }
    }
}

private fun ConnectProblem.text(): StringResource =
    when (this) {
        ConnectProblem.NotOurCode -> Res.string.sync_server_problem_scan
        ConnectProblem.ScannerNotReady -> Res.string.sync_server_problem_scanner
        ConnectProblem.NotAnAddress -> Res.string.sync_server_problem_address
        ConnectProblem.NeedsHttps -> Res.string.sync_server_problem_https
        ConnectProblem.WrongCode -> Res.string.sync_server_problem_code
        ConnectProblem.Unreachable -> Res.string.sync_server_problem_unreachable
        ConnectProblem.NotAllowed -> Res.string.sync_server_not_allowed
    }

// The same in every language.
private const val ADDRESS_LIKE = "192.168.1.10"
private const val CODE_LIKE = "XXXX-XXXX"

private const val GUIDE = "https://github.com/Tidesx3/LioraTracker/blob/main/docs/server.md"
