package com.wusui.androidautoclick.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import com.wusui.androidautoclick.ui.components.SectionLabel
import com.wusui.androidautoclick.ui.components.SettingsGroup
import com.wusui.androidautoclick.ui.components.SettingsOrder
import com.wusui.androidautoclick.ui.components.SettingsRow
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SettingsTraversalTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun orderConstantsPlaceStartBetweenPermissionsAndHelp() {
        assertTrue(SettingsOrder.START > SettingsOrder.PERMISSIONS)
        assertTrue(SettingsOrder.START < SettingsOrder.HELP)
    }

    @Test
    fun headingsAndStartRowAreReadBeforeHelp() {
        rule.setContent {
            SettingsTheme {
                Column {
                    SettingsGroup(SettingsOrder.PERMISSIONS) {
                        SectionLabel("權限")
                        SettingsRow(title = "無障礙服務", onClick = {})
                    }
                    SettingsGroup(SettingsOrder.START) {
                        SectionLabel("開始")
                        SettingsRow(title = "開始 AUTO-C", onClick = {})
                    }
                    SettingsGroup(SettingsOrder.HELP) {
                        SectionLabel("說明")
                        SettingsRow(
                            title = "操作概要",
                            subtitle = "很長的說明，不該排在開始之前",
                            paragraph = true
                        )
                    }
                }
            }
        }
        val indexed = rule.onAllNodes(
            SemanticsMatcher("has traversal index") {
                it.config.contains(SemanticsProperties.TraversalIndex)
            }
        ).fetchSemanticsNodes()
        fun indexOf(text: String): Float {
            val node = indexed.first { node ->
                val texts = node.config.getOrNull(SemanticsProperties.Text) ?: emptyList()
                texts.any { ann -> ann.text.contains(text) }
            }
            return node.config[SemanticsProperties.TraversalIndex]
        }
        val permissions = indexOf("權限")
        val start = indexOf("開始 AUTO-C")
        val help = indexOf("操作概要")
        assertTrue("start $start should follow permissions $permissions", start > permissions)
        assertTrue("start $start should precede help $help", start < help)
        val headingLabels = indexed
            .filter { it.config.contains(SemanticsProperties.Heading) }
            .map { node ->
                val label = (node.config.getOrNull(SemanticsProperties.Text) ?: emptyList())
                    .joinToString(separator = "") { ann -> ann.text }
                node.config[SemanticsProperties.TraversalIndex] to label
            }
            .sortedBy { pair -> pair.first }
            .map { pair -> pair.second }
        assertTrue(headingLabels.indexOfFirst { it.contains("權限") } < headingLabels.indexOfFirst { it.contains("開始") })
        assertTrue(headingLabels.indexOfFirst { it.contains("開始") } < headingLabels.indexOfFirst { it.contains("說明") })
    }
}
