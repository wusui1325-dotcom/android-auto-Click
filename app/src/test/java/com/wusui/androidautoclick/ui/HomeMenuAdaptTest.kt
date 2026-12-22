package com.wusui.androidautoclick.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "en-rUS-mdpi")
class HomeMenuAdaptTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    @Config(qualifiers = "en-rUS-w390dp-h844dp-mdpi")
    fun phoneOpensFullScreenMenuByDefaultWithTallStartBanner() {
        rule.setContent {
            Box(Modifier.fillMaxSize().testTag("viewport")) {
                SettingsTheme { HomeExperience() }
            }
        }
        rule.onNodeWithTag("phone-menu-pane").assertIsDisplayed()
        rule.onNodeWithTag("menu-toggle-button").assertIsDisplayed()

        val banner = rule.onNodeWithTag("menu-start-banner").assertIsDisplayed()
        val bannerBounds = banner.getUnclippedBoundsInRoot()
        val bannerHeight = bannerBounds.bottom - bannerBounds.top
        assertTrue("Start banner should be tall (>= 88dp), got $bannerHeight", bannerHeight >= 88.dp)

        // Tap a menu item to enter its detail page
        rule.onNodeWithText("Control bar").performClick()
        rule.onNodeWithTag("phone-detail-pane").assertIsDisplayed()

        // Tap top-left circular menu button to return to full-screen menu
        rule.onNodeWithTag("menu-toggle-button").performClick()
        rule.onNodeWithTag("phone-menu-pane").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "en-rUS-w900dp-h700dp-mdpi")
    fun tabletOpensLeft30PercentMenuByDefaultAndToggles() {
        rule.setContent {
            Box(Modifier.fillMaxSize().testTag("viewport")) {
                SettingsTheme { HomeExperience() }
            }
        }
        val viewport = rule.onNodeWithTag("viewport").getUnclippedBoundsInRoot()
        val menuBounds = rule.onNodeWithTag("tablet-menu-pane").assertIsDisplayed().getUnclippedBoundsInRoot()
        val detailBounds = rule.onNodeWithTag("tablet-detail-pane").assertIsDisplayed().getUnclippedBoundsInRoot()

        val totalWidth = (viewport.right - viewport.left).value
        val menuWidth = (menuBounds.right - menuBounds.left).value
        val detailWidth = (detailBounds.right - detailBounds.left).value
        val ratio = menuWidth / totalWidth

        assertTrue("Tablet left menu should be ~30% width, got $ratio", ratio in 0.27f..0.33f)
        assertTrue("Tablet detail pane should be ~70% width, got ${detailWidth / totalWidth}", (detailWidth / totalWidth) in 0.67f..0.73f)

        // Collapse left menu via top-left circular button
        rule.onNodeWithTag("menu-toggle-button").performClick()
        assertTrue(rule.onAllNodesWithTag("tablet-menu-pane").fetchSemanticsNodes().isEmpty())
        rule.onNodeWithTag("tablet-detail-pane").assertIsDisplayed()

        // Re-open left menu via top-left circular button
        rule.onNodeWithTag("menu-toggle-button").performClick()
        rule.onNodeWithTag("tablet-menu-pane").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "en-rUS-w390dp-h844dp-mdpi")
    fun helpCircleButtonOpensDialog() {
        rule.setContent {
            SettingsTheme { HomeExperience() }
        }
        rule.onAllNodesWithTag("help-circle-button", useUnmergedTree = true)[0].performClick()
        rule.onNodeWithText("OK").assertIsDisplayed().performClick()
    }
}
