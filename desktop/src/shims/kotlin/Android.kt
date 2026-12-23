// Just enough of Android's names for the code shared with the Android app to compile here (see build.gradle.kts).
package android.util

object Log {
    private fun line(tag: String, m: String, e: Throwable?) { tv.ghostcable.desktop.log("$tag: $m" + (e?.let { " ($it)" } ?: "")) }
    @JvmStatic fun i(tag: String, m: String): Int { line(tag, m, null); return 0 }
    @JvmStatic fun w(tag: String, m: String): Int { line(tag, m, null); return 0 }
    @JvmStatic fun e(tag: String, m: String, e: Throwable? = null): Int { line(tag, m, e); return 0 }
}

object Base64 {
    const val NO_WRAP = 2
    fun encodeToString(b: ByteArray, flags: Int): String = java.util.Base64.getEncoder().encodeToString(b)
    fun decode(s: String, flags: Int): ByteArray = java.util.Base64.getDecoder().decode(s)
}

/** kXML is what Android itself uses. */
object Xml { fun newPullParser(): org.xmlpull.v1.XmlPullParser = org.kxml2.io.KXmlParser() }
