package com.wusui.androidautoclick.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.wusui.androidautoclick.ui.components.ActionButton
import com.wusui.androidautoclick.ui.components.CircleBack
import com.wusui.androidautoclick.ui.components.NumberField
import com.wusui.androidautoclick.ui.components.SettingsRow
import com.wusui.androidautoclick.ui.components.SwitchRow
import com.wusui.androidautoclick.ui.layout.AdaptLayout
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "en-rUS-mdpi")
class SettingsAdaptTest {

    @get:Rule
    val rule = createComposeRule()

    @Test @Config(qualifiers = "en-rUS-w320dp-h568dp-mdpi") fun phone320x568() = exercise(320, 568)

    @Test @Config(qualifiers = "en-rUS-w390dp-h844dp-mdpi") fun phone390x844() = exercise(390, 844)

    @Test @Config(qualifiers = "en-rUS-w430dp-h932dp-mdpi") fun phone430x932() = exercise(430, 932)

    @Test @Config(qualifiers = "en-rUS-w740dp-h360dp-mdpi") fun landscape740x360() = exercise(740, 360)

    @Test @Config(qualifiers = "en-rUS-w844dp-h390dp-mdpi") fun landscape844x390() = exercise(844, 390)

    @Test @Config(qualifiers = "en-rUS-w768dp-h1024dp-mdpi") fun tablet768x1024() = exercise(768, 1024)

    @Test @Config(qualifiers = "en-rUS-w1024dp-h768dp-mdpi") fun tablet1024x768() = exercise(1024, 768)

    @Test @Config(qualifiers = "en-rUS-w1280dp-h800dp-mdpi") fun desktop1280x800() = exercise(1280, 800)

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h568dp-mdpi", fontScale = 1.6f)
    fun largeFontOnSmallPhoneDoesNotOverflow() {
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 1.6f)) {
                Box(Modifier.fillMaxSize().testTag("viewport")) {
                    SettingsTheme { HomeScreen() }
                }
            }
        }
        assertNoHorizontalOverflow()
        rule.onNodeWithText("Start AUTO-C").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Quick guide").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun sharedControlsKeepATouchFloorOnANarrowWidth() {
        rule.setContent {
            Column(Modifier.width(220.dp).testTag("viewport")) {
                SettingsRow(
                    title = "Accessibility (default)",
                    subtitle = "Settings → Accessibility → AutoClick",
                    trailing = "Authorization needed",
                    showArrow = true,
                    onClick = {}
                )
                ActionButton("Apply the current parameters", onClick = {})
                CircleBack {}
                NumberField(value = "1200", onChange = {}, suffix = "ms")
                SwitchRow(
                    title = "Click jitter",
                    subtitle = "Small random offset so taps are less uniform",
                    checked = true,
                    onChange = {}
                )
            }
        }
        assertNoHorizontalOverflow()
        assertTouchTargets()
    }

    private fun exercise(width: Int, height: Int) {
        rule.setContent {
            Box(Modifier.fillMaxSize().testTag("viewport")) {
                SettingsTheme { HomeScreen() }
            }
        }
        val column = AdaptLayout.columnWidthDp(width)
        val columnNode = rule.onNodeWithTag("settings-column")
        if (width >= 640 && height >= AdaptLayout.SHORT_HEIGHT_DP) {
            columnNode.assertIsDisplayed()
        } else {
            columnNode.assertWidthIsEqualTo(column.dp)
        }
        assertNoHorizontalOverflow()
        assertTouchTargets()
        rule.onNodeWithText("Quick guide").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Version").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Bar size").performScrollTo().performClick()
        val start = rule.onNodeWithText("Start AUTO-C")
        if (height < AdaptLayout.SHORT_HEIGHT_DP) {
            start.assertIsDisplayed().performClick()
        } else {
            start.performScrollTo().performClick()
        }
        assertNoHorizontalOverflow()
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h568dp-mdpi", fontScale = 1.3f)
    fun fontScale13At320DoesNotOverflow() = fontScaledHome(1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h568dp-mdpi", fontScale = 1.5f)
    fun fontScale15At320DoesNotOverflow() = fontScaledHome(1.5f)

    @Test
    @Config(qualifiers = "zh-rTW-w320dp-h568dp-mdpi", fontScale = 1.3f)
    fun fontScale13TraditionalChineseDoesNotOverflow() = fontScaledHome(1.3f, startLabel = "開始 AUTO-C")

    @Test
    @Config(qualifiers = "zh-rTW-w320dp-h568dp-mdpi", fontScale = 1.5f)
    fun fontScale15TraditionalChineseDoesNotOverflow() = fontScaledHome(1.5f, startLabel = "開始 AUTO-C")

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h360dp-mdpi")
    fun splitScreen320x360KeepsStartOnScreen() = shortWindowShowsStart("Start AUTO-C")

    @Test
    @Config(qualifiers = "en-rUS-w600dp-h390dp-mdpi")
    fun splitScreen600x390KeepsStartOnScreen() = shortWindowShowsStart("Start AUTO-C")

    @Test
    @Config(qualifiers = "zh-rTW-w320dp-h360dp-mdpi")
    fun splitScreenTraditionalChineseKeepsStartOnScreen() = shortWindowShowsStart("開始 AUTO-C")

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h568dp-mdpi", fontScale = 1.5f)
    fun longEnglishAndChineseLabelsStayInside320() {
        val zh = "錄製序列仍需開啟無障礙（依賴系統點擊事件）。Root 只負責播放點擊與滑動。"
        val en = "Recording still needs Accessibility (it relies on system click events). Root is only used to play taps and swipes."
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 1.5f)) {
                Box(Modifier.width(320.dp).testTag("viewport")) {
                    SettingsRow(
                        title = zh,
                        subtitle = en,
                        trailing = "Authorization needed",
                        showArrow = true,
                        onClick = {}
                    )
                }
            }
        }
        assertNoHorizontalOverflow()
        val title = rule.onNodeWithText(zh, substring = true, useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val trailing = rule.onNodeWithText("Authorization needed", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val overlaps = title.left < trailing.right && trailing.left < title.right &&
            title.top < trailing.bottom && trailing.top < title.bottom
        assertTrue("title and trailing overlap", !overlaps)
    }

    private fun fontScaledHome(scale: Float, startLabel: String = "Start AUTO-C") {
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = scale)) {
                Box(Modifier.fillMaxSize().testTag("viewport")) {
                    SettingsTheme { HomeScreen() }
                }
            }
        }
        assertNoHorizontalOverflow()
        assertTouchTargets()
        rule.onNodeWithText(startLabel).performScrollTo().assertIsDisplayed()
        assertNoHorizontalOverflow()
    }

    private fun shortWindowShowsStart(label: String) {
        rule.setContent {
            Box(Modifier.fillMaxSize().testTag("viewport")) {
                SettingsTheme { HomeScreen() }
            }
        }
        rule.onNodeWithText(label).assertIsDisplayed()
        assertNoHorizontalOverflow()
        assertTouchTargets()
    }

    private fun assertTouchTargets() {
        val nodes = rule.onAllNodes(hasClickAction())
        val count = nodes.fetchSemanticsNodes().size
        val short = (0 until count).mapNotNull { index ->
            val label = nodes[index].fetchSemanticsNode()
                .config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text } ?: "unlabeled"
            val bounds = nodes[index].getUnclippedBoundsInRoot()
            val h = bounds.bottom - bounds.top
            if (h < AdaptLayout.TOUCH_MIN_DP.dp) "$label=$h" else null
        }
        assertTrue(short.joinToString(" | "), short.isEmpty())
    }

    private fun assertNoHorizontalOverflow() {
        val viewport = rule.onNodeWithTag("viewport").fetchSemanticsNode().boundsInRoot
        val nodes = rule.onAllNodes(SemanticsMatcher("any") { true }, useUnmergedTree = true)
            .fetchSemanticsNodes()
        for (node in nodes) {
            val b = node.boundsInRoot
            if (b.width <= 0f || b.height <= 0f) continue
            assertTrue(
                "left ${b.left} outside ${viewport.left}",
                b.left >= viewport.left - 1.5f
            )
            assertTrue(
                "right ${b.right} outside ${viewport.right}",
                b.right <= viewport.right + 1.5f
            )
        }
    }
}
