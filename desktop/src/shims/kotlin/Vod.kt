package org.imdtv.iptvtv.ui.vod

import org.imdtv.iptvtv.data.model.Episode
import org.imdtv.iptvtv.data.model.Kind

data class VodItem(val id: Long, val kind: Kind, val streamUrl: String?)
data class VodDetail(val episodes: List<Episode>)
