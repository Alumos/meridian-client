package app.meridian.client.api

import kotlinx.serialization.Serializable

/** `GET /api/v1/cinema/items/{id}`: a movie or series with its seasons, episodes and files. */
@Serializable
data class ItemDetail(
    val item: ItemRecord,
    val libraryName: String = "",
    val genres: List<String> = emptyList(),
    val tagline: String? = null,
    val seriesStatus: String? = null,
    val cast: List<CastMember> = emptyList(),
    val seasons: List<Season> = emptyList(),
    val episodes: List<Episode> = emptyList(),
    val files: List<MediaFile> = emptyList(),
    val streamsByFile: Map<String, List<MediaStream>> = emptyMap(),
    val progressByFile: Map<String, Progress> = emptyMap(),
    val primaryFileId: String? = null,
    val isFavorite: Boolean = false,
) {
    val isSeries: Boolean get() = item.mediaKind != "movie"

    /** Seasons that have episodes, specials (season 0) last. */
    val playableSeasons: List<Int>
        get() = episodes.filter { it.primaryFileId != null }
            .map { it.seasonNumber }
            .distinct()
            .sortedWith(compareBy({ it == 0 }, { it }))

    /**
     * What the main button plays: for a series the episode being watched, else the first unwatched
     * one after the last watched, else the first; for a movie its primary file.
     */
    fun playTarget(): PlayTarget? {
        if (!isSeries) {
            val file = primaryFileId ?: return null
            val progress = progressByFile[file]
            val resume = progress?.takeUnless { it.isPlayed }?.positionMs ?: 0
            return PlayTarget(file, null, resume)
        }
        val ordered = episodes.filter { it.primaryFileId != null && it.seasonNumber > 0 }
            .sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber }))
            .ifEmpty { episodes.filter { it.primaryFileId != null } }
        if (ordered.isEmpty()) return null
        val started = ordered.filter { !it.isPlayed && it.positionMs > 0 }
            .maxByOrNull { it.seasonNumber * 100_000 + it.episodeNumber }
        val lastWatched = ordered.indexOfLast { it.isPlayed }
        val episode = started
            ?: ordered.drop(lastWatched + 1).firstOrNull()
            ?: ordered.first()
        return PlayTarget(episode.primaryFileId!!, episode, if (episode.isPlayed) 0 else episode.positionMs)
    }

    /** The playable episode after [episodeId], across seasons; specials only follow specials. */
    fun episodeAfter(episodeId: String?): Episode? {
        val ordered = episodes.filter { it.primaryFileId != null }
            .sortedWith(compareBy({ it.seasonNumber == 0 }, { it.seasonNumber }, { it.episodeNumber }))
        val current = ordered.indexOfFirst { it.id == episodeId }
        if (current < 0) return null
        return ordered.getOrNull(current + 1)?.takeIf { it.seasonNumber != 0 || ordered[current].seasonNumber == 0 }
    }
}

/** A file to play, with the episode it belongs to and where to resume. */
data class PlayTarget(val mediaFileId: String, val episode: Episode?, val resumeMs: Long)

@Serializable
data class ItemRecord(
    val id: String,
    val libraryId: String = "",
    val mediaKind: String,
    val title: String,
    val originalTitle: String? = null,
    val releaseYear: Int? = null,
    val contentRating: String? = null,
    val overview: String? = null,
    val posterPath: String? = null,
    val backdropPath: String? = null,
    val ratingTmdb: Float? = null,
)

@Serializable
data class CastMember(
    val name: String,
    val character: String? = null,
    val avatarSha256: String? = null,
)

@Serializable
data class Season(
    val id: String,
    val seasonNumber: Int,
    val title: String? = null,
    val episodeCount: Int = 0,
)

@Serializable
data class Episode(
    val id: String,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val title: String? = null,
    val overview: String? = null,
    val stillPath: String? = null,
    val runtimeSec: Int? = null,
    val primaryFileId: String? = null,
    val durationMs: Long? = null,
    val positionMs: Long = 0,
    val isPlayed: Boolean = false,
) {
    val progress: Float
        get() = if (isPlayed) 1f else durationMs?.takeIf { it > 0 }?.let { (positionMs.toFloat() / it).coerceIn(0f, 1f) } ?: 0f
}

@Serializable
data class MediaFile(
    val id: String,
    val episodeId: String? = null,
    val sizeBytes: Long = 0,
    val specTags: SpecTags = SpecTags(),
    val durationMs: Long? = null,
)

@Serializable
data class SpecTags(
    val resolution: String? = null,
    val source: String? = null,
    val dynamicRange: String? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
)

@Serializable
data class MediaStream(
    val streamIndex: Int,
    val streamType: String,
    val codecName: String = "",
    val language: String? = null,
    val title: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val frameRate: Double? = null,
    val channels: Int? = null,
    val isDefault: Boolean = false,
) {
    /** `日语 · AAC · 5.1`, or the track's own title when it has one. */
    val label: String
        get() = listOfNotNull(
            title?.takeIf { it.isNotBlank() } ?: languageName(language),
            codecName.uppercase().takeIf { it.isNotBlank() },
            channels?.let(::channelLayout),
        ).joinToString(" · ").ifEmpty { "音轨 $streamIndex" }
}

private val LANGUAGES = mapOf(
    "zh" to "中文", "chi" to "中文", "zho" to "中文", "cmn" to "普通话", "yue" to "粤语",
    "ja" to "日语", "jpn" to "日语", "en" to "英语", "eng" to "英语",
    "ko" to "韩语", "kor" to "韩语", "fr" to "法语", "fre" to "法语", "fra" to "法语",
    "de" to "德语", "ger" to "德语", "deu" to "德语", "es" to "西班牙语", "spa" to "西班牙语",
    "ru" to "俄语", "rus" to "俄语", "th" to "泰语", "tha" to "泰语",
)

fun languageName(code: String?): String? {
    val key = code?.lowercase()?.substringBefore('-')?.takeIf { it.isNotBlank() && it != "und" } ?: return null
    return LANGUAGES[key] ?: key
}

private fun channelLayout(channels: Int): String = when (channels) {
    1 -> "单声道"
    2 -> "立体声"
    6 -> "5.1"
    8 -> "7.1"
    else -> "${channels} 声道"
}

@Serializable
data class Progress(
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val isPlayed: Boolean = false,
)
