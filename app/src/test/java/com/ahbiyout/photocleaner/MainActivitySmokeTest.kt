package com.ahbiyout.photocleaner

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MainActivitySmokeTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    // 컨트롤 펼침 상태는 DataStore에 저장되므로 테스트 간 순서에 의존하지 않도록 먼저 맞춥니다.
    private fun ensureControlsCollapsed() {
        val activity = compose.activity
        val collapse = compose.onAllNodesWithText(activity.getString(R.string.action_collapse_menu))
        if (collapse.fetchSemanticsNodes().isNotEmpty()) {
            collapse[0].performClick()
            compose.waitForIdle()
        }
        compose.onNodeWithText(activity.getString(R.string.action_expand_menu)).assertIsDisplayed()
    }

    private fun ensureControlsExpanded() {
        val activity = compose.activity
        val expand = compose.onAllNodesWithText(activity.getString(R.string.action_expand_menu))
        if (expand.fetchSemanticsNodes().isNotEmpty()) {
            expand[0].performClick()
            compose.waitForIdle()
        }
        compose.onNodeWithText(activity.getString(R.string.action_collapse_menu)).assertIsDisplayed()
    }

    @Test
    fun showsTopBarControlsAndExpandsMenu() {
        val activity = compose.activity
        ensureControlsCollapsed()
        compose.onNodeWithText(activity.getString(R.string.app_title)).assertIsDisplayed()
        compose.onNodeWithText(activity.getString(R.string.action_start_scan)).assertIsDisplayed()
        compose.onNodeWithText(activity.getString(R.string.action_expand_menu)).performClick()
        compose.onNodeWithText(activity.getString(R.string.action_collapse_menu)).assertIsDisplayed()
        compose.onNodeWithText(activity.getString(R.string.action_find_sequences)).assertIsDisplayed()
    }

    @Test
    fun sortDropdownShowsLocalizedEnumLabelsAndAppliesSelection() {
        val activity = compose.activity
        val sortLabel = activity.getString(R.string.filter_sort)
        val newest = activity.getString(R.string.sort_mode_date_desc)
        val bySize = activity.getString(R.string.sort_mode_size_desc)

        ensureControlsExpanded()
        compose.onNodeWithText(activity.getString(R.string.filter_dropdown_value, sortLabel, newest)).performClick()
        compose.onNodeWithText(bySize).performClick()
        compose.onNodeWithText(activity.getString(R.string.filter_dropdown_value, sortLabel, bySize)).assertIsDisplayed()
    }
}
