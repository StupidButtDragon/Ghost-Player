package org.imdtv.iptvtv.player

import android.content.Context
import android.util.Log
import android.view.Surface
import dev.jdtech.mpv.MPVLib

/** What [MpvPlayer] asks of libmpv; a stand-in takes its place in tests, which can't load the native library. */
internal interface MpvCore {
    interface Events {
        /** From libmpv's own thread. */
        fun event(id: Int)
        /** From libmpv's own thread: an observed property changed. */
        fun property(name: String, value: Any?)
        /** From libmpv's own thread: an error or warning in words. */
        fun problem(text: String)
    }
    fun create(context: Context, options: Map<String, String>, observed: Map<String, Int>, events: Events)
    fun set(name: String, value: String)
    fun command(vararg args: String)
    fun attach(surface: Surface)
    fun detach()
}

/** The library allows one instance in the app: only the main player uses it, never a Multi-Watch tile. */
internal object LibMpv : MpvCore {
    /** The APK holds libmpv for ARM only (TV boxes, sticks, phones), and it needs Android 8. */
    val available: Boolean by lazy {
        android.os.Build.VERSION.SDK_INT >= 26 && runCatching { System.loadLibrary("mpv"); System.loadLibrary("player") }
            .onFailure { Log.i("IptvPlayer", "libmpv isn't in this build: ${it.message}") }.isSuccess
    }

    override fun create(context: Context, options: Map<String, String>, observed: Map<String, Int>, events: MpvCore.Events) {
        MPVLib.create(context.applicationContext)
        for ((k, v) in options) if (MPVLib.setOptionString(k, v) < 0) Log.w("IptvPlayer", "libmpv refused $k=$v")
        MPVLib.addObserver(object : MPVLib.EventObserver {
            override fun eventProperty(name: String) = events.property(name, null)
            override fun eventProperty(name: String, value: Long) = events.property(name, value)
            override fun eventProperty(name: String, value: Double) = events.property(name, value)
            override fun eventProperty(name: String, value: Boolean) = events.property(name, value)
            override fun eventProperty(name: String, value: String) = events.property(name, value)
            override fun event(id: Int) = events.event(id)
        })
        MPVLib.addLogObserver { prefix, level, text -> if (level <= MPVLib.MPV_LOG_LEVEL_WARN) events.problem("$prefix: ${text.trim()}") }
        MPVLib.init()
        for ((name, format) in observed) MPVLib.observeProperty(name, format)
    }
    override fun set(name: String, value: String) = MPVLib.setPropertyString(name, value)
    override fun command(vararg args: String) = MPVLib.command(arrayOf(*args))
    override fun attach(surface: Surface) = MPVLib.attachSurface(surface)
    override fun detach() = MPVLib.detachSurface()
}
