package tv.ghostcable.desktop

import kotlinx.coroutines.delay
import org.imdtv.iptvtv.data.model.Kind
import java.awt.Robot
import java.io.File
import javax.imageio.ImageIO

/**
 * Walks through the real app against the pretend provider in ci/provider.py, for the build machines: GHOST_SELF_TEST names the folder
 * for its pictures and result.txt. Never runs for users.
 */
suspend fun selfTest(app: App, window: java.awt.Window, out: File) {
    out.mkdirs(); val lines = ArrayList<String>(); var ok = true
    suspend fun note(what: () -> String, check: suspend () -> Boolean) { val good = check(); ok = ok && good; lines += (if (good) "ok   " else "FAIL ") + what() }
    suspend fun wait(secs: Int, f: () -> Boolean): Boolean { repeat(secs * 5) { if (f()) return true; delay(200) }; return f() }
    suspend fun shot(name: String) { delay(1200); window.toFront(); ImageIO.write(Robot().createScreenCapture(window.bounds), "png", File(out, "$name.png")) }
    try {
        val at = System.getenv("GHOST_SELF_TEST_SERVER")
        shot("1-start")
        app.add(Playlist("wrong", "Wrong", PlaylistType.XTREAM, at, "test", "nope", "")); wait(20) { app.problem != null }
        note({ "a wrong password is refused: ${app.problem}" }) { app.problem != null && app.config.playlists.isEmpty() }; shot("2-wrong-password")
        app.add(Playlist("test", "Test provider", PlaylistType.XTREAM, at, "test", "pass", ""))
        note({ "the playlist loads" }) { wait(30) { app.catalogue != null } }; val c = app.catalogue!!
        note({ "${c.channels.size} channels, ${c.movies.size} movies, ${c.series.size} series" }) { c.channels.size > 20 && c.movies.size > 5 && c.series.isNotEmpty() }
        note({ "the guide loads for ${app.guide?.channels}" }) { wait(30) { (app.guide?.channels ?: 0) > 10 } }
        note({ "the login is not readable on disk" }) { !File(dataDir, "config.json").readText().contains("\"pass\"") }
        app.watch(c.channels.first { !isDivider(it) })
        note({ "a channel plays: ${app.player.state}" }) { wait(30) { app.player.state == PlayState.PLAYING && app.player.frames > 60 } }; shot("3-live")
        val f = app.player.frames; delay(3000); note({ "${(app.player.frames - f) / 3} pictures a second, ${app.player.picture}" }) { app.player.frames - f > 45 }
        app.theatre = true; shot("4-theatre"); app.zap(1); val g = app.player.frames; note({ "the next channel plays" }) { wait(20) { app.player.state == PlayState.PLAYING && app.player.frames > g + 30 } }
        app.fullscreen = true; shot("5-fullscreen"); app.fullscreen = false; delay(500); app.leaveTheatre(); app.stop()
        app.page = Page.GUIDE; shot("6-guide")
        val now = System.currentTimeMillis(); val back = c.channels.first { it.archiveDays != null && app.guide!!.day(it).any { p -> p.stop < now - 3 * 3_600_000L } }
        val old = app.guide!!.day(back).last { it.stop < now - 3 * 3_600_000L }
        app.watchPast(back, old); note({ "catch-up plays ${old.title}, ${span(app.length)} long" }) { wait(30) { app.player.state == PlayState.PLAYING && app.player.frames > 60 && app.length == old.stop - old.start } }; shot("6b-catch-up")
        app.seek(10 * 60_000); note({ "catch-up jumps, now at ${span(app.position)}" }) { wait(30) { app.player.state == PlayState.PLAYING && app.position in 600_000..660_000 } }; app.stop()
        app.set { it.copy(recordTo = File(dataDir, "recordings").path) }
        app.record(back, old.title, old.start, old.stop); note({ "a past programme is saved: ${app.config.recordings.map { it.state }} ${app.config.recordings.map { it.note }}" }) { wait(40) { app.config.recordings.firstOrNull()?.state == RecState.DONE } }
        val live = c.channels.first { it.name == "Goal Zone HD" }; app.recordNow(live); note({ "a channel records" }) { wait(20) { (app.recorder.running.firstOrNull()?.let { app.recorder.sizes[it.id] } ?: 0) > 300_000 } }
        note({ "closing asks first while it records" }) { !app.mayClose() }; shot("6c-close"); app.closing = false; app.page = Page.RECORDINGS; shot("6d-recordings")
        app.recordNow(live); note({ "the recording stops and is kept" }) { wait(10) { app.config.recordings.last().let { it.state == RecState.DONE && it.size > 300_000 } } }
        app.play(app.config.recordings.last()); val h = app.player.frames; note({ "the recording plays" }) { wait(20) { app.player.state == PlayState.PLAYING && app.player.frames > h + 30 } }; shot("6e-recording"); app.stop()
        app.page = Page.SPORTS; note({ "SportsHub has ${app.sports.games?.size} games" }) { wait(40) { (app.sports.games?.size ?: 0) >= 2 } }
        app.sports.games?.firstOrNull { it.state == org.imdtv.iptvtv.data.sports.GameState.IN }?.let { app.sports.open(it) }
        note({ "the game is on ${app.sports.onTv?.map { it.channel.name }}" }) { wait(15) { app.sports.onTv?.firstOrNull()?.channel?.name == "Goal Zone HD" } }; shot("6f-sports")
        val picked = app.sports.sport; app.sports.choose(null); app.sports.tab = SportsHub.Tab.ON_NOW; note({ "the guide's sport is found" }) { app.sports.onNow(System.currentTimeMillis()).any { (_, on) -> on.any { it.name == "Goal Zone HD" } } }; shot("6g-sport-on-now")
        app.sports.choose(picked); app.sports.tab = SportsHub.Tab.FOLLOW; shot("6h-follow"); app.sports.tab = SportsHub.Tab.GAMES
        app.page = Page.MOVIES; shot("7-movies"); app.open(c.movies.first()); note({ "a movie's page loads" }) { wait(15) { app.movieDetail != null } }; shot("8-movie")
        app.start(c.movies.first(), false); note({ "the quality question: ${app.ask?.choices?.map { it.label }}" }) { wait(10) { (app.ask?.choices?.size ?: 0) > 1 } }; shot("9-quality")
        app.ask!!.choices.first().start(); note({ "the movie plays, ${span(app.player.length)}" }) { wait(30) { app.player.state == PlayState.PLAYING && app.player.length > 60_000 } }
        app.player.seek(40_000); note({ "it jumps to 0:40, now ${span(app.player.position)}" }) { wait(10) { app.player.position in 39_000..60_000 && app.player.state == PlayState.PLAYING } }; delay(1500)
        val sound = app.player.audio.size; note({ "$sound sound track(s)" }) { sound > 0 }; shot("10-player"); app.stop()
        note({ "its place is kept" }) { app.config.places.values.any { it.at >= 39_000 } }
        app.closeDetail(); app.page = Page.SERIES; app.open(c.series.first()); note({ "a series' episodes load" }) { wait(15) { !app.showDetail?.episodes.isNullOrEmpty() } }; shot("11-series"); app.closeDetail()
        app.page = Page.SETTINGS; shot("12-settings"); note({ "episodes keep places apart" }) { app.place(Kind.SERIES, "x") == null }
    } catch (e: Throwable) { note({ "stopped: ${e.stackTraceToString().take(1500)}" }) { false } }
    File(out, "result.txt").writeText((lines + if (ok) "ALL OK" else "FAILED").joinToString("\n") + "\n")
    app.close(); Runtime.getRuntime().halt(if (ok) 0 else 1)
}
