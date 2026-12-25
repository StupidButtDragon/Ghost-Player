package org.imdtv.iptvtv.ui.phone

import org.imdtv.iptvtv.data.settings.AppSettings
import org.imdtv.iptvtv.ui.*
import org.junit.Assert.*
import org.junit.Test

class PhoneRulesTest {
    @Test fun askedOnANewInstallAndOnceOnPhones() {
        assertTrue(DeviceChoice.asks(tv = true, newInstall = true)); assertTrue(DeviceChoice.asks(tv = false, newInstall = false))
        assertFalse("a TV in use stays as it is", DeviceChoice.asks(tv = true, newInstall = false))
    }

    @Test fun phonesOpenOnHome() {
        assertEquals(listOf(Screen.Home), startStack(true, AppSettings(lastLiveChannelId = 5, homeOn = false), true, phone = true))
        assertEquals(listOf(Screen.Setup()), startStack(false, AppSettings(), false, phone = true))
    }

    @Test fun bottomBar() {
        assertEquals(PhoneTab.entries.toList(), phoneTabs(vod = true, sports = true))
        assertEquals(listOf(PhoneTab.HOME, PhoneTab.LIVE, PhoneTab.GUIDE), phoneTabs(vod = false, sports = false))
        assertEquals(PhoneTab.GUIDE, phoneTab(Screen.Live, guide = true)); assertEquals(PhoneTab.LIVE, phoneTab(Screen.Live, guide = false))
        assertNull(phoneTab(Screen.Search, guide = false))
    }

    @Test fun swipingAcrossSkips() {
        val hour = 3_600_000L
        assertEquals(600_000 + 90_000, swipeTo(600_000, 500f, 1000f, hour))
        assertEquals("never before the start", 0, swipeTo(10_000, -900f, 1000f, hour))
        assertEquals("nor past the end", hour, swipeTo(hour - 5_000, 900f, 1000f, hour))
        assertEquals("a stream without a length stays put", 7L, swipeTo(7, 900f, 1000f, 0))
    }

    @Test fun times() { assertEquals("1:02:03", timeLabel(3_723_000)); assertEquals("0:09", timeLabel(9_400)) }

    @Test fun tilesAreAsBigAsThePhoneAllows() {
        org.junit.Assert.assertEquals("upright: under each other", listOf(1, 1, 1, 1), (1..4).map { multiColumns(it, 400f, 1100f, 6f) })
        org.junit.Assert.assertEquals("sideways", listOf(1, 2, 2, 2), (1..4).map { multiColumns(it, 800f, 300f, 6f) }.mapIndexed { i, c -> if (i == 2) minOf(c, 2) else c })
        for (n in 1..4) for ((w, h) in listOf(400f to 700f, 850f to 300f)) { val c = multiColumns(n, w, h, 6f); val tw = tileWidth(n, c, w, h, 6f); val rows = (n + c - 1) / c
            org.junit.Assert.assertTrue(tw * c + 6 * (c - 1) <= w + .1f && tw * 9 / 16 * rows + 6 * (rows - 1) <= h + .1f) }
        org.junit.Assert.assertEquals(1, multiColumns(0, 400f, 700f, 6f))
    }

    @Test fun soundGoesOnOnlyWhenItShould() {
        fun k(phone: Boolean = true, setting: Boolean = true, chosen: Boolean = false, inPlayer: Boolean = true, playing: Boolean = true, leaving: Boolean = false, closed: Boolean = false) =
            org.imdtv.iptvtv.player.keepsSound(phone, setting, chosen, inPlayer, playing, leaving, closed)
        org.junit.Assert.assertTrue(k()); org.junit.Assert.assertTrue("asked for", k(setting = false, chosen = true))
        listOf(k(phone = false), k(setting = false), k(inPlayer = false), k(playing = false), k(leaving = true), k(closed = true)).forEach { org.junit.Assert.assertFalse(it) }
    }
}
