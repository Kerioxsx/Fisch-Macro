package com.ostify.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ostify.app.MainViewModel
import com.ostify.app.UiState
import com.ostify.core.SpotifyAuth
import java.io.IOException
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SpotifyTab(state: UiState, viewModel: MainViewModel) {
    val context = LocalContext.current
    if (!state.connected) {
        var clientId by rememberSaveable { mutableStateOf(state.clientId) }
        Text("Not connected", style = MaterialTheme.typography.titleLarge)
        Text(
            "Create an app at developer.spotify.com/dashboard, add ${SpotifyAuth.REDIRECT_URI} as a redirect URI, " +
                "add your account under user management, then paste its Client ID. Playback control needs Premium.",
        )
        OutlinedTextField(clientId, { clientId = it }, label = { Text("Client ID") }, singleLine = true)
        Button(
            enabled = clientId.isNotBlank(),
            onClick = { viewModel.signInUrl(clientId)?.let { open(context, it) } },
        ) { Text("Connect Spotify") }
        return
    }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Connected" + (state.userName?.let { " as $it" } ?: ""), Modifier.weight(1f))
        OutlinedButton(onClick = viewModel::disconnect) { Text("Disconnect") }
    }
    Text(
        "Disconnecting deletes your tokens and each game's soundtrack choice from this device.",
        style = MaterialTheme.typography.bodySmall,
    )

    val playback = state.playback
    val track = playback?.track
    if (playback == null || track == null) {
        Text("Spotify reports nothing playing. Open Spotify and play something so this device becomes available.")
        OutlinedButton(onClick = { openSpotify(context) }) { Text("Open Spotify") }
        return
    }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Artwork(track.artworkUrl)
        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
            Text(track.name, style = MaterialTheme.typography.titleLarge)
            Text(track.artists)
            Text(
                (if (playback.isPlaying) "Playing" else "Paused") +
                    (playback.device?.let { " on ${it.name}" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
            )
            track.externalUrl?.let { url ->
                TextButton(onClick = { open(context, Uri.parse(url)) }) { Text("Open in Spotify") }
            }
        }
    }

    val restricted = playback.device?.isRestricted == true
    var dragged by remember(track.uri) { mutableStateOf<Float?>(null) }
    Slider(
        value = dragged ?: playback.progressMs.toFloat(),
        onValueChange = { dragged = it },
        onValueChangeFinished = {
            dragged?.let { viewModel.seek(it.toLong()) }
            dragged = null
        },
        valueRange = 0f..track.durationMs.coerceAtLeast(1).toFloat(),
        enabled = !restricted,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = viewModel::previous, enabled = !restricted) { Text("Previous") }
        Button(onClick = viewModel::togglePlay, enabled = !restricted) {
            Text(if (playback.isPlaying) "Pause" else "Play")
        }
        OutlinedButton(onClick = viewModel::next, enabled = !restricted) { Text("Next") }
    }
    if (restricted) Text("This device does not accept remote control.")
    Text("Music and artwork from Spotify.", style = MaterialTheme.typography.bodySmall)
}

/** Artwork is shown uncropped and unaltered, and kept in memory only. */
@Composable
private fun Artwork(url: String?) {
    var bitmap by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url) {
        val address = url?.takeIf { it.startsWith("https://") } ?: return@LaunchedEffect
        bitmap = withContext(Dispatchers.IO) {
            try {
                URL(address).openStream().use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
            } catch (e: IOException) {
                null
            }
        }
    }
    bitmap?.let { Image(it, contentDescription = "Album artwork", Modifier.size(128.dp)) }
}

internal fun open(context: Context, uri: Uri) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
    } catch (e: ActivityNotFoundException) {
        // No browser or handler installed; there is nothing useful to launch.
    }
}

private fun openSpotify(context: Context) {
    val intent = context.packageManager.getLaunchIntentForPackage("com.spotify.music")
    if (intent != null) context.startActivity(intent) else open(context, Uri.parse("https://open.spotify.com"))
}
