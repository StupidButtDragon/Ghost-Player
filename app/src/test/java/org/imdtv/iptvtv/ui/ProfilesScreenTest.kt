package org.imdtv.iptvtv.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import org.imdtv.iptvtv.data.db.ProfileEntity
import org.imdtv.iptvtv.data.parental.Pin
import org.imdtv.iptvtv.data.settings.ThemeId
import org.imdtv.iptvtv.ui.theme.LocalTheme
import org.imdtv.iptvtv.ui.theme.themeOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, qualifiers = "w960dp-h540dp-xhdpi")
@OptIn(ExperimentalTestApi::class)
class ProfilesScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    /** With the remote alone: right to the locked profile, a wrong PIN, then the right one. */
    @Test fun aLockedProfileOpensWithItsPin() {
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        var mode: InputModeManager? = null
        var picked: String? = null
        val list = listOf(ProfileEntity(1, "Main", 0, active = true), ProfileEntity(2, "Sam", 1, pin = Pin.hash("5525")))
        rule.setContent {
            mode = LocalInputModeManager.current
            CompositionLocalProvider(LocalTheme provides themeOf(ThemeId.CELESTIAL_GLASS)) { ProfilePicker(list, false) { picked = it.name } }
        }
        rule.runOnIdle { mode!!.requestInputMode(InputMode.Keyboard) }
        fun key(k: List<Key>) = k.forEach { rule.onAllNodes(isFocused()).onLast().performKeyInput { pressKey(it) }; rule.waitForIdle() }
        key(listOf(Key.DirectionRight, Key.DirectionCenter))
        assertNull("asks first", picked)
        // The pad starts on 5.
        key(listOf(Key.DirectionCenter, Key.DirectionCenter, Key.DirectionCenter, Key.DirectionCenter))
        Thread.sleep(800); rule.waitForIdle()
        assertNull("5555 is wrong", picked)
        key(listOf(Key.DirectionCenter, Key.DirectionCenter, Key.DirectionUp, Key.DirectionCenter, Key.DirectionDown, Key.DirectionCenter))
        rule.waitUntil(5_000) { picked != null }
        assertEquals("Sam", picked)
    }
}
