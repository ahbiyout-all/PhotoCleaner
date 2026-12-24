package com.ahbiyout.photocleaner

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MainActivitySmokeTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun showsTopBarControlsAndExpandsMenu() {
        val activity = compose.activity
        compose.onNodeWithText(activity.getString(R.string.app_title)).assertIsDisplayed()
        compose.onNodeWithText(activity.getString(R.string.action_start_scan)).assertIsDisplayed()
        compose.onNodeWithText(activity.getString(R.string.action_expand_menu)).performClick()
        compose.onNodeWithText(activity.getString(R.string.action_collapse_menu)).assertIsDisplayed()
        compose.onNodeWithText(activity.getString(R.string.action_find_sequences)).assertIsDisplayed()
    }
}
