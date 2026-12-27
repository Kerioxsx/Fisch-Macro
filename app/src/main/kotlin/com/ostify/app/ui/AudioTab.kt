package com.ostify.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ostify.app.MainViewModel
import com.ostify.app.UiState

@Composable
fun AudioTab(state: UiState, viewModel: MainViewModel) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Resume once if Spotify pauses while a game starts (needs detection)", Modifier.weight(1f))
        Switch(checked = state.autoResume, onCheckedChange = viewModel::setAutoResume)
    }
    Section(
        "What OSTify does",
        "It starts the Spotify soundtrack for the selected game. It plays no audio itself and never requests " +
            "audio focus.",
    )
    Section(
        "What OSTify cannot do",
        "It cannot mute only the music inside another app. Spotify's API has no such feature, and Android gives " +
            "no app control over another app's internal mix.",
    )
    Section(
        "Silence a game's music and keep its effects",
        "1. Open the game's own audio options and set Music or BGM to 0, leaving SFX and Voice up.\n" +
            "2. If the game has no such slider, check for a game-specific mod or patch.\n" +
            "3. Emulator and container volume usually lowers music and effects together, so avoid using it for this.\n" +
            "4. Record what worked in the game's profile.",
    )
    Section(
        "If Spotify stops when the game starts",
        "Another app took audio focus. Press play in Spotify or OSTify. Behavior differs between games and " +
            "emulators, so test each one.",
    )
    Section("Source separation", "Not implemented. It is a research idea only.")
}

@Composable
private fun Section(title: String, body: String) {
    Text(title, style = MaterialTheme.typography.titleMedium)
    Text(body)
}
