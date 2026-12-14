package com.example.game

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.ProjectInfinityApp
import com.example.R
import com.example.game.core.GameManager
import com.example.game.core.GameScreen
import com.example.game.settings.GraphicsQuality
import com.example.ui.theme.ProjectInfinityTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GameUiRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `manifest declares zero internet permissions and app name is Project Infinity`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Project Infinity", context.getString(R.string.app_name))

        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS
        )
        val requested = pkgInfo.requestedPermissions?.toList().orEmpty()
        assertFalse("Phase 1 offline build must not request INTERNET", requested.contains(android.Manifest.permission.INTERNET))
    }

    @Test
    fun `main menu gates Continue Game, labels planned modes honestly, and flows through gameplay, save, pause, and settings`() {
        val manager = GameManager(tempFolder.newFolder("ui_flow"), enableAudioHardware = false)

        composeTestRule.setContent {
            ProjectInfinityTheme {
                ProjectInfinityApp(
                    gameManager = manager,
                    onExitGame = {},
                    enable3dViewport = false // GLSurfaceView skipped in headless Robolectric JVM
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. Main menu visible; unimplemented modes honestly labeled
        composeTestRule.onNodeWithTag("main_menu_screen").assertIsDisplayed()
        composeTestRule.onNodeWithText("PLANNED").assertIsDisplayed()
        composeTestRule.onNodeWithText("UNAVAILABLE IN PHASE 1").assertIsDisplayed()
        assertFalse("Continue Game should be disabled before any save exists", manager.uiState.value.hasValidSave)

        // 2. Open Settings from Main Menu and switch Graphics Quality to High
        composeTestRule.onNodeWithTag("menu_settings_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("graphics_preset_high").performClick()
        composeTestRule.waitForIdle()
        assertEquals(GraphicsQuality.HIGH, manager.settingsManager.current.graphicsQuality)
        composeTestRule.onNodeWithTag("settings_back_button").performClick()
        composeTestRule.waitForIdle()

        // 3. Start New Game -> HUD & Minimap & Controls appear
        composeTestRule.onNodeWithTag("menu_new_game_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(GameScreen.PLAYING, manager.uiState.value.screen)
        composeTestRule.onNodeWithTag("hud_vitals_panel").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hud_minimap").assertIsDisplayed()
        composeTestRule.onNodeWithTag("virtual_joystick").assertIsDisplayed()
        composeTestRule.onNodeWithTag("jump_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sprint_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("crouch_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("camera_reset_button").assertIsDisplayed()

        // 4. Pause -> Save Game -> Return to Main Menu -> Continue Game now enabled!
        composeTestRule.onNodeWithTag("pause_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pause_overlay").assertIsDisplayed()

        composeTestRule.onNodeWithTag("pause_save_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue("Save should now exist after manual save", manager.saveManager.hasValidSave())

        composeTestRule.onNodeWithTag("pause_main_menu_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue("Continue Game should be enabled after saving", manager.uiState.value.hasValidSave)

        // 5. Click Continue Game -> restores directly into PLAYING state
        composeTestRule.onNodeWithTag("menu_continue_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(GameScreen.PLAYING, manager.uiState.value.screen)
    }
}
