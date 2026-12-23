package org.imdtv.iptvtv.ui
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import kotlinx.coroutines.runBlocking
import org.imdtv.iptvtv.*
import org.imdtv.iptvtv.data.db.*
import org.imdtv.iptvtv.data.model.Kind
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
/** The real activity: asked who is watching, it starts again under the one picked, and only asks at the next opening. */
@RunWith(RobolectricTestRunner::class)
@Config(application = IptvApp::class, qualifiers = "w960dp-h540dp-xhdpi")
class ProfileSwitchTest {
    private fun wait(what: String, ms: Int = 15000, done: () -> Boolean) { val end = System.currentTimeMillis() + ms; while (!done()) { if (System.currentTimeMillis() > end) fail("no: $what"); org.robolectric.shadows.ShadowLooper.idleMainLooper(20, java.util.concurrent.TimeUnit.MILLISECONDS); Thread.sleep(20) } }
    @Test fun switching() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<IptvApp>()
        runCatching { androidx.work.WorkManager.initialize(app, androidx.work.Configuration.Builder().build()) }
        val c = app.container
        runBlocking {
            val p = c.db.insertTestProvider(); c.providerRepository.setActive(p)
            c.db.movieDao().upsert(listOf(MovieEntity(providerId = p, categoryId = null, remoteId = "m", name = "m", poster = null, year = null, rating = null, streamUrl = "http://h/m")))
            c.db.favouriteDao().add(FavouriteEntity(p, Kind.MOVIE, c.db.movieDao().remoteIds(p).single().id, 1))
            c.profiles.ensureMain("Main"); c.profiles.add("Sam", 1)
        }
        val s = ActivityScenario.launch(MainActivity::class.java)
        var vm: AppViewModel? = null; var act: MainActivity? = null
        fun read() = s.onActivity { act = it; vm = ViewModelProvider(it)[AppViewModel::class.java] }
        read(); val first = vm!!; val firstAct = act
        wait("asks") { first.stack.value == listOf(Screen.Profiles) && first.profiles.value.size == 2 }
        first.selectTab(Tab.MOVIES); assertEquals(listOf(Screen.Profiles), first.stack.value)
        s.onActivity { first.useProfile(first.profiles.value[1]) }
        wait("restarted") { read(); act !== firstAct && vm !== first }
        val second = vm!!
        wait("in") { second.stack.value.last().let { it != Screen.Loading } }
        assertNotEquals(listOf(Screen.Profiles), second.stack.value)
        runBlocking { assertEquals(listOf(false, true), c.db.profileDao().all().map { it.active }); assertEquals(0, c.db.favouriteDao().list(1, Kind.MOVIE).size) }
        s.close()
        val s2 = ActivityScenario.launch(MainActivity::class.java)
        var third: AppViewModel? = null; s2.onActivity { third = ViewModelProvider(it)[AppViewModel::class.java] }
        wait("asks again") { third!!.stack.value == listOf(Screen.Profiles) && third!!.profiles.value.size == 2 }
        s2.onActivity { third!!.useProfile(third!!.profiles.value[1]) }
        wait("straight in") { third!!.stack.value.last().let { it != Screen.Loading && it != Screen.Profiles } }
    }
}
