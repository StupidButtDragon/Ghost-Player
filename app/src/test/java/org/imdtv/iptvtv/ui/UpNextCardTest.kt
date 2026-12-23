package org.imdtv.iptvtv.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import org.imdtv.iptvtv.data.model.Episode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w960dp-h540dp-mdpi")
class UpNextCardTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val ep = Episode("e4", 1, 4, "The Signal", null, null, null, "http://x/e4")

    @Test fun countsDownNamesTheEpisodeAndPlaysIt() {
        var shade by mutableFloatStateOf(0f)
        var played = 0
        rule.setContent { UpNextCard(NextUp("u", true, ep, {}, {}), { shade }, Modifier) { played++ } }
        rule.onNodeWithText("Up next in 10 s").assertIsDisplayed()
        rule.onNodeWithText("S1E4 · The Signal").assertIsDisplayed()
        shade = .75f
        rule.onNodeWithText("Up next in 3 s").assertIsDisplayed()
        rule.onNodeWithText("Play Now", substring = true).performTouchInput { click() }
        rule.runOnIdle { assertEquals(1, played) }
    }

    @Test fun withoutAutoPlayNothingCountsDown() {
        rule.setContent { UpNextCard(NextUp("u", false, ep, {}, {}), { .5f }, Modifier) {} }
        rule.onNodeWithText("Up next").assertIsDisplayed()
    }

    @Test fun seconds() = assertEquals(listOf(10, 5, 1, 0), listOf(0f, .5f, .95f, 1f).map(::nextSeconds))
}
