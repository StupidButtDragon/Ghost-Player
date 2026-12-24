package org.imdtv.iptvtv.data.repo

import org.imdtv.iptvtv.data.catalogue.channelStrip
import org.imdtv.iptvtv.data.catalogue.displayName
import org.imdtv.iptvtv.data.db.ChannelEntity
import org.imdtv.iptvtv.data.db.SortBy
import org.junit.Assert.assertEquals
import org.junit.Test

class ChannelSortTest {
    private fun ch(id: Long, name: String) = ChannelEntity(id = id, providerId = 1, categoryId = 1, remoteId = "$id", name = name, logo = null, number = null, tvgId = null, streamUrl = "u")

    @Test fun aToZGoesByTheShownNameAndKeepsEqualNamesInOrder() {
        val l = listOf("UK| Zed", "élan", "UK| alpha", "Beta", "UK| Beta", "Echo", "beta").mapIndexed { i, n -> ch(i.toLong(), n) }
        for (strip in listOf(emptyList(), channelStrip("UK", true))) {
            val want = l.sortedWith(compareBy(java.text.Collator.getInstance()) { it.displayName(strip) })
            assertEquals(want, ChannelSort.sorted(l, SortBy.AZ, strip))
        }
    }
}
