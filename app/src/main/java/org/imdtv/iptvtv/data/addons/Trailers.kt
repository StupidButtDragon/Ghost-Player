package org.imdtv.iptvtv.data.addons

import android.content.Context
import android.content.Intent
import android.net.Uri

private val YOUTUBE_ID = Regex("[A-Za-z0-9_-]{11}")
private val YOUTUBE_URL = Regex("(?:youtu\\.be/|[?&]v=|/embed/|/shorts/)([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])")

/** The video's YouTube number from what a provider sends as its trailer: the number itself or any of YouTube's addresses. */
fun youtubeId(s: String?): String? = s?.trim()?.let { t -> if (YOUTUBE_ID.matches(t)) t else YOUTUBE_URL.find(t)?.groupValues?.get(1) }

/** Plays the trailer [id] in YouTube, or in the browser; without one, YouTube's own search for [search]. False = nothing here can. */
fun openTrailer(context: Context, id: String?, search: String): Boolean {
    val web = if (id != null) "https://www.youtube.com/watch?v=$id" else "https://www.youtube.com/results?search_query=" + Uri.encode(search)
    return listOfNotNull(id?.let { "vnd.youtube:$it" }, web).any { u ->
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }
}

/** Someone in a title. [photo]: a picture address. */
data class CastMember(val id: Long, val name: String, val role: String?, val photo: String?)

/** What a title's page adds from TMDB. */
data class TitleExtras(val trailer: String?, val cast: List<CastMember>)

/** An actor's page: who they are, and the titles they are in as [tmdbKey]s, best known first. */
data class Person(val id: Long, val name: String, val photo: String?, val biography: String?, val born: String?, val died: String?, val place: String?,
                  val films: List<String>, val series: List<String>)
