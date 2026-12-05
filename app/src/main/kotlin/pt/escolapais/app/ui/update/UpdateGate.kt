package pt.escolapais.app.ui.update

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.escolapais.app.BuildConfig
import pt.escolapais.app.EscolaPaisApp
import pt.escolapais.app.R
import pt.escolapais.app.update.ReleaseInfo
import pt.escolapais.app.update.UpdateController
import pt.escolapais.app.update.UpdateState

@Composable
fun rememberUpdateController(): UpdateController =
    (LocalContext.current.applicationContext as EscolaPaisApp).container.updates

/** Procura atualizações sempre que a app volta a primeiro plano e mostra o diálogo da versão nova. */
@Composable
fun UpdateGate() {
    val controller = rememberUpdateController()
    val state by controller.state.collectAsStateWithLifecycle()
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) controller.onForeground() }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    when (val s = state) {
        is UpdateState.Available -> UpdateDialog(
            s.rel, onDismiss = controller::dismiss,
            confirm = { TextButton(onClick = controller::startUpdate) { Text(stringResource(R.string.update_action)) } },
        ) { NotesBlock(s.rel) }
        is UpdateState.Downloading -> UpdateDialog(s.rel, onDismiss = {}, confirm = {}) {
            Text(stringResource(R.string.update_downloading))
            Spacer(Modifier.height(16.dp))
            if (s.progress > 0f) LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        is UpdateState.NeedsPermission -> UpdateDialog(
            s.rel, onDismiss = controller::dismiss,
            confirm = { TextButton(onClick = controller::askPermission) { Text(stringResource(R.string.update_permission_open)) } },
        ) { Text(stringResource(R.string.update_permission)) }
        is UpdateState.Ready -> UpdateDialog(
            s.rel, onDismiss = controller::dismiss,
            confirm = { TextButton(onClick = controller::install) { Text(stringResource(R.string.update_install_now)) } },
        ) { Text(stringResource(R.string.update_ready)) }
        UpdateState.Failed -> AlertDialog(
            onDismissRequest = controller::dismiss,
            text = { Text(stringResource(R.string.update_failed)) },
            confirmButton = { TextButton(onClick = controller::dismiss) { Text(stringResource(R.string.action_ok)) } },
        )
        UpdateState.Idle -> {}
    }
}

@Composable
private fun UpdateDialog(
    rel: ReleaseInfo,
    onDismiss: () -> Unit,
    confirm: @Composable () -> Unit,
    body: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.update_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.update_version_line, rel.versionName, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(12.dp))
                body()
            }
        },
        confirmButton = confirm,
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.update_later)) } },
    )
}

@Composable
private fun NotesBlock(rel: ReleaseInfo) {
    rel.notes?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
}
