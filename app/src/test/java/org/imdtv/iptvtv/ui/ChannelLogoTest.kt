package org.imdtv.iptvtv.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.imdtv.iptvtv.IptvApp
import org.imdtv.iptvtv.data.db.ChannelEntity
import org.imdtv.iptvtv.data.settings.LogoKind
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = IptvApp::class, sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChannelLogoTest {
    @get:Rule val rule = createComposeRule()
    private val server = okhttp3.mockwebserver.MockWebServer()
    private val png = java.io.ByteArrayOutputStream().also { Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

    @org.junit.After fun stop() = server.shutdown()

    private fun show(logo: String?, epg: String?) {
        val ch = ChannelEntity(id = 1, providerId = 1, categoryId = 1, remoteId = "1", name = "One", logo = logo, epgLogo = epg, number = 7, tvgId = null, streamUrl = "u")
        rule.setContent { ChannelLogo(ch, listOf(LogoKind.PLAYLIST, LogoKind.EPG), Modifier.size(56.dp, 40.dp)) }
    }
    private fun numberShown() = rule.onAllNodes(hasText("7")).fetchSemanticsNodes().isNotEmpty()
    private fun wait(done: () -> Boolean) = rule.waitUntil(10_000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); done() }

    @Test fun aLogoTakesTheNumbersPlace() {
        server.enqueue(okhttp3.mockwebserver.MockResponse().setBody(okio.Buffer().write(png)))
        show(server.url("/a.png").toString(), null)
        wait { !numberShown() }
    }

    @Test fun aMissingLogoFallsToTheNextAndIsNotAskedForAgain() {
        server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(r: okhttp3.mockwebserver.RecordedRequest) =
                if (r.path == "/b.png") okhttp3.mockwebserver.MockResponse().setBody(okio.Buffer().write(png)) else okhttp3.mockwebserver.MockResponse().setResponseCode(404)
        }
        val gone = server.url("/gone.png").toString()
        show(gone, server.url("/b.png").toString())
        wait { !numberShown() }
        assertEquals(true, MissingLogos.has(gone))
        assertEquals(2, server.requestCount)
    }

    @Test fun aBrokenLogoLeavesTheNumber() {
        server.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(500))
        val url = server.url("/busy.png").toString()
        show(url, null)
        wait { server.requestCount == 1 }
        rule.waitForIdle()
        assertEquals(true, numberShown())
        assertEquals(false, MissingLogos.has(url)) // a busy server is asked again next time
    }
}
