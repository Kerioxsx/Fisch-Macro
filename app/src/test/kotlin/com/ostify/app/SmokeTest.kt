package com.ostify.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Runs the real activity on a simulated Android, with no Spotify account. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SmokeTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun `starts disconnected and cannot connect without a client id`() {
        compose.onNodeWithText("Not connected").assertIsDisplayed()
        compose.onNodeWithText("Connect Spotify").assertIsNotEnabled()
    }

    @Test
    fun `every tab opens and the profile editor shows`() {
        compose.onNodeWithText("Games").performClick()
        compose.onNodeWithText("No game profiles yet.").assertIsDisplayed()
        compose.onNodeWithText("Start detection").assertIsNotEnabled()
        compose.onNodeWithText("Add game").performClick()
        compose.onNodeWithText("Game name").performTextInput("Hades")
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Audio").performClick()
        compose.onNodeWithText("What OSTify cannot do").assertIsDisplayed()
    }
}
