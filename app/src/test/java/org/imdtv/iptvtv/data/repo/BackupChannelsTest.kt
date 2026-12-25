package org.imdtv.iptvtv.data.repo

import kotlinx.coroutines.test.runTest
import org.imdtv.iptvtv.data.db.*
import org.imdtv.iptvtv.data.model.Kind
import org.imdtv.iptvtv.data.settings.AppSettings
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BackupChannelsTest {
    private lateinit var db: AppDatabase
    @Before fun setUp() { db = inMemoryDb() }
    @After fun tearDown() { db.close() }

    @Test fun copiesShareAKey() {
        for (n in listOf("UK: BBC One HD", "BBC 1 FHD", "|UK| BBC One ᴿᴬᵂ", "BBC One VIP", "bbc one backup")) assertEquals(n, "bbc 1", copyKey(n))
        assertNotEquals(copyKey("Sky Sports 1"), copyKey("Sky Sports 2"))
        assertNotEquals(copyKey("ITV"), copyKey("ITV 2")); assertNotEquals(copyKey("Film4"), copyKey("Film4 +1"))
        for (n in listOf("PPV 12", "Event 3", "Arsenal v Chelsea", "24 HD", "")) assertEquals(n, "", copyKey(n))
    }

    private suspend fun add(p: Long, name: String, cat: Long? = null, edit: (ChannelEntity) -> ChannelEntity = { it }): ChannelEntity {
        db.channelDao().upsert(listOf(edit(ChannelEntity(providerId = p, categoryId = cat, remoteId = name, name = name, logo = null, number = null, tvgId = null, streamUrl = "http://$p/$name"))))
        return db.channelDao().shownForGuide(p).find { it.name == name } ?: ChannelEntity(providerId = p, categoryId = cat, remoteId = name, name = name, logo = null, number = null, tvgId = null, streamUrl = "")
    }

    @Test fun ownPlaylistFirstThenBestAndNeverAHiddenOrForeignOne() = runTest {
        val a = db.insertTestProvider("a"); val b = db.insertTestProvider("b"); val off = db.insertTestProvider("off"); db.providerDao().setEnabled(off, false)
        db.categoryDao().upsert(listOf(CategoryEntity(providerId = a, kind = Kind.LIVE, remoteId = "h", name = "Hidden", hidden = true), CategoryEntity(providerId = a, kind = Kind.LIVE, remoteId = "l", name = "Adult", parentalLock = true)))
        val cats = db.categoryDao().byRemoteIds(a, Kind.LIVE).associate { it.remoteId to it.id }
        val ch = add(a, "UK: Sky News HD")
        add(a, "DE: Sky News"); add(a, "UK: Sky News 2"); add(a, "UK: Sky News Extra"); add(off, "Sky News 4K")
        add(a, "UK: Sky News FHD", cats["h"]); add(a, "Sky News 1080p", cats["l"]); add(a, "Sky News UHD") { it.copy(hidden = true) }
        val sd = add(a, "UK: Sky News SD"); val far = add(b, "Sky News 4K"); val far2 = add(b, "UK| Sky News")
        val tried = HashSet<Long>(); val s = AppSettings()
        fun step(want: ChannelEntity?, elsewhere: Boolean = false) = kotlinx.coroutines.runBlocking { val n = BackupChannels.next(db, ch, tried, elsewhere, s); assertEquals(want?.name, n?.name); n?.let { tried += it.id } }
        step(sd); step(far); step(far2); step(null)
        tried.clear(); step(far, elsewhere = true)
        assertNull(BackupChannels.next(db, ch.copy(name = "PPV 1"), emptySet(), false, s))
    }
}
