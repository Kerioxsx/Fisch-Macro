package com.ostify.app.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ostify.app.MainViewModel
import com.ostify.app.SessionService
import com.ostify.app.UiState
import com.ostify.app.hasUsageAccess
import com.ostify.app.launchableApps
import com.ostify.core.GameProfile
import com.ostify.core.SpotifyUri
import com.ostify.core.SuppressionMethod
import java.util.UUID

@Composable
fun GamesTab(state: UiState, viewModel: MainViewModel) {
    val context = LocalContext.current
    val detecting by SessionService.running.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<GameProfile?>(null) }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        SessionService.start(context)
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Automatic game detection", style = MaterialTheme.typography.titleMedium)
            Text("Optional. Needs Android's usage access so OSTify can see which app is in front.")
            if (detecting) {
                Button(onClick = { SessionService.stop(context) }) { Text("Stop detection") }
            } else {
                Button(
                    enabled = state.connected,
                    onClick = {
                        when {
                            !hasUsageAccess(context) ->
                                context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                            Build.VERSION.SDK_INT >= 33 -> askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                            else -> SessionService.start(context)
                        }
                    },
                ) { Text("Start detection") }
            }
        }
    }

    Button(onClick = { editing = GameProfile(UUID.randomUUID().toString(), "", "") }) { Text("Add game") }
    if (state.profiles.isEmpty()) Text("No game profiles yet.")

    state.profiles.forEach { profile ->
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = profile.id in state.activeIds, onClick = { viewModel.select(profile.id) })
                    Text(profile.name, style = MaterialTheme.typography.titleMedium)
                }
                Text("Soundtrack: ${profile.soundtrackName ?: profile.soundtrackUri ?: "none"}")
                Text("Game music: ${profile.suppression.label}")
                if (profile.notes.isNotBlank()) Text(profile.notes, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { viewModel.launch(profile) }) { Text("Launch") }
                    OutlinedButton(onClick = { editing = profile }) { Text("Edit") }
                    TextButton(onClick = { viewModel.delete(profile.id) }) { Text("Delete") }
                }
            }
        }
    }

    editing?.let { profile ->
        ProfileEditor(profile, state, onDismiss = { editing = null }) {
            viewModel.save(it)
            editing = null
        }
    }
}

@Composable
private fun ProfileEditor(
    initial: GameProfile,
    state: UiState,
    onDismiss: () -> Unit,
    onSave: (GameProfile) -> Unit,
) {
    val context = LocalContext.current
    val apps = remember { launchableApps(context) }
    var draft by remember(initial.id) { mutableStateOf(initial) }
    var link by remember(initial.id) { mutableStateOf(initial.soundtrackUri.orEmpty()) }
    val parsed = SpotifyUri.parse(link)

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = draft.name.isNotBlank() && draft.packageName.isNotBlank() &&
                    (link.isBlank() || parsed != null),
                onClick = {
                    val name = state.playlists.firstOrNull { it.uri == parsed?.value }?.name
                        ?: draft.soundtrackName.takeIf { parsed?.value == initial.soundtrackUri }
                    onSave(draft.copy(soundtrackUri = parsed?.value, soundtrackName = name))
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = { Text("Game profile") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(draft.name, { draft = draft.copy(name = it) }, label = { Text("Game name") })

                Heading("App that runs it")
                Choices(apps.map { it.packageName to it.label }, draft.packageName) {
                    draft = draft.copy(packageName = it)
                }

                Heading("Soundtrack")
                OutlinedTextField(
                    link,
                    { link = it },
                    label = { Text("Spotify link or URI") },
                    isError = link.isNotBlank() && parsed == null,
                )
                Choices(state.playlists.map { p -> p.uri to p.name + (p.trackCount?.let { " ($it)" } ?: "") }, link) {
                    link = it
                }

                Heading("How is the game's own music turned off?")
                Choices(SuppressionMethod.entries.map { it.name to it.label }, draft.suppression.name) {
                    draft = draft.copy(suppression = SuppressionMethod.valueOf(it))
                }
                OutlinedTextField(draft.notes, { draft = draft.copy(notes = it) }, label = { Text("Setup notes") })
            }
        },
    )
}

@Composable
private fun Heading(text: String) {
    Text(text, Modifier.padding(top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall)
}

@Composable
private fun Choices(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) {
        options.forEach { (value, label) ->
            Row(
                Modifier.fillMaxWidth().clickable { onSelect(value) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = value == selected, onClick = { onSelect(value) })
                Text(label)
            }
        }
    }
}
