package org.imdtv.iptvtv.data.repo

/** As in the Android app's ChannelMerge.kt, whose file needs its database. */
private val SUPER = Regex("""[\u00B2\u00B3\u00B9\u1D2C-\u1D6A\u1D9B-\u1DBF\u2070-\u209F\u2C7D]+""")
internal fun plain(name: String): String = java.text.Normalizer.normalize(SUPER.replace(name) { " " + it.value }, java.text.Normalizer.Form.NFKC)
