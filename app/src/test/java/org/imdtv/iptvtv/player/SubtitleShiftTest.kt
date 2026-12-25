package org.imdtv.iptvtv.player

import androidx.media3.common.C
import androidx.media3.exoplayer.Renderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
class SubtitleShiftTest {
    @Test fun everythingIsPassedOnAndTheTimeIsShifted() {
        val calls = ArrayList<String>(); var final = false; var delay = 1_500
        val real = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Renderer::class.java)) { _, m, a ->
            calls += m.name + a.orEmpty().filterIsInstance<Long>().joinToString(",", "(", ")")
            when (m.returnType) { Boolean::class.java -> m.name == "isCurrentStreamFinal" && final; Long::class.java -> 7L; Int::class.java -> C.TRACK_TYPE_TEXT; String::class.java -> "text"; else -> null }
        } as Renderer
        val r: Renderer = SubtitleShift(real) { delay }
        r.render(10_000_000, 5); r.resetPosition(2_000_000); delay = -500; r.render(10_000_000, 5)
        assertEquals(listOf("render(8500000,5)", "resetPosition(500000)", "render(10500000,5)"), calls)
        assertTrue(!r.isEnded); final = true; assertTrue("never keeps a film from ending", r.isEnded)
        // Java's default methods too: Kotlin's `by` leaves them out.
        calls.clear(); r.setPlaybackSpeed(1f, 2f); r.enableMayRenderStartOfStream(); r.release(); assertEquals(7L, r.getDurationToProgressUs(0, 0))
        assertEquals(listOf("setPlaybackSpeed()", "enableMayRenderStartOfStream()", "release()", "getDurationToProgressUs(500000,0)"), calls)
        val own = SubtitleShift::class.java.declaredMethods.map { it.name }.toSet()
        assertEquals("a default method of a newer Media3 isn't passed on", emptyList<String>(), Renderer::class.java.methods.filter { it.isDefault }.map { it.name }.filter { it !in own })
    }
}
