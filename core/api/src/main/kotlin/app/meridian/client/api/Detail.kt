package app.meridian.client.api

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToLong

/** `GET /api/v1/cinema/items/{id}`: a movie or series with its seasons, episodes and files. */
@Serializable
data class ItemDetail(
    val item: ItemRecord,
    val libraryName: String = "",
    val genres: List<String> = emptyList(),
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

    /** A movie whose main file is watched, or a series with every playable episode watched. */
    val isPlayed: Boolean
        get() = if (isSeries) {
            episodes.filter { it.primaryFileId != null }.let { it.isNotEmpty() && it.all(Episode::isPlayed) }
        } else {
            primaryFileId?.let { progressByFile[it]?.isPlayed } ?: false
        }

    /** Seasons that have episodes, specials (season 0) last. */
    val playableSeasons: List<Int>
        get() = episodes.filter { it.primaryFileId != null }
            .map { it.seasonNumber }
            .distinct()
            .sortedWith(compareBy({ it == 0 }, { it }))

    /**
     * What the main button plays: for a series the episode being watched, else the first unwatched
     * one after the last watched, else the first; for a movie its primary file. [chosen] is an
     * episode the viewer picked instead.
     */
    fun playTarget(chosen: String? = null): PlayTarget? {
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
        val episode = episodes.firstOrNull { it.id == chosen && it.primaryFileId != null }
            ?: started
            ?: ordered.drop(lastWatched + 1).firstOrNull()
            ?: ordered.first()
        return PlayTarget(episode.primaryFileId!!, episode, if (episode.isPlayed) 0 else episode.positionMs)
    }

    /** [fileId]'s audio tracks in file order, the order the player numbers them in. */
    fun audioTracks(fileId: String?): List<MediaStream> =
        streamsByFile[fileId].orEmpty().filter { it.streamType == "audio" }.sortedBy { it.streamIndex }

    /** Subtitles inside [fileId], in file order; sidecar files are only known once playback starts. */
    fun subtitleTracks(fileId: String?): List<MediaStream> =
        streamsByFile[fileId].orEmpty().filter { it.streamType == "subtitle" }.sortedBy { it.streamIndex }

    fun videoTracks(fileId: String?): List<MediaStream> =
        streamsByFile[fileId].orEmpty().filter { it.streamType == "video" }.sortedBy { it.streamIndex }

    /** Each site's score as shown, in display order; [tomatoes] comes from [MeridianClient.tomatoes]. */
    fun ratings(tomatoes: Int?): List<Pair<RatingSite, String>> = listOfNotNull(
        score(item.ratingImdb)?.let { RatingSite.Imdb to it },
        tomatoes?.let { RatingSite.Tomatoes to "$it%" },
        score(item.ratingTmdb)?.let { RatingSite.Tmdb to it },
    )

    /**
     * What [target] is: running time, air date (the year for a movie), resolution, dynamic range,
     * frame rate and size, each left out when unknown.
     */
    fun facts(target: PlayTarget?): List<String> {
        val file = target?.let { t -> files.firstOrNull { it.id == t.mediaFileId } }
        val episode = target?.episode
        val seconds = episode?.runtimeSec?.toLong()?.takeIf { it > 0 }
            ?: (file?.durationMs ?: episode?.durationMs)?.takeIf { it > 0 }?.div(1000)
        val video = target?.let { streamsByFile[it.mediaFileId] }?.firstOrNull { it.streamType == "video" }
        return listOfNotNull(
            seconds?.let(::runningTime),
            episode?.airedOn?.let(::chineseDate) ?: item.releaseYear?.toString(),
            file?.specTags?.resolution?.takeIf { it.isNotBlank() }?.uppercase(Locale.ROOT),
            file?.specTags?.dynamicRange?.takeIf { it.isNotBlank() }?.uppercase(Locale.ROOT),
            video?.frameRate?.takeIf { it > 0 }?.let { frameRate(it) + "FPS" },
            file?.sizeBytes?.takeIf { it > 0 }?.let(::fileSize),
        )
    }

    /** The playable episode after [episodeId], across seasons; specials only follow specials. */
    fun episodeAfter(episodeId: String?): Episode? = episodeBeside(episodeId, 1)

    fun episodeBefore(episodeId: String?): Episode? = episodeBeside(episodeId, -1)

    private fun episodeBeside(episodeId: String?, step: Int): Episode? {
        val ordered = episodes.filter { it.primaryFileId != null }
            .sortedWith(compareBy({ it.seasonNumber == 0 }, { it.seasonNumber }, { it.episodeNumber }))
        val current = ordered.indexOfFirst { it.id == episodeId }
        if (current < 0) return null
        return ordered.getOrNull(current + step)?.takeIf { (it.seasonNumber == 0) == (ordered[current].seasonNumber == 0) }
    }

    /** The playable episodes of the season [episodeId] is in, in order. */
    fun episodesAround(episodeId: String?): List<Episode> {
        val season = episodes.firstOrNull { it.id == episodeId }?.seasonNumber ?: return emptyList()
        return episodes.filter { it.seasonNumber == season && it.primaryFileId != null }.sortedBy { it.episodeNumber }
    }
}

enum class RatingSite(val label: String) { Imdb("IMDb"), Tomatoes("烂番茄"), Tmdb("TMDB") }

/** `8.4`; `null` for a missing score and for 0, which means nobody has voted. */
internal fun score(value: Float?): String? = value?.takeIf { it > 0 }?.let { String.format(Locale.ROOT, "%.1f", it) }

@Serializable
internal data class ItemRatings(val tomatoes: Int? = null)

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
    val ratingImdb: Float? = null,
    val metadataJson: ItemMetadata = ItemMetadata(),
) {
    val collection: CollectionRef? get() = metadataJson.collection
    val logoPath: String? get() = metadataJson.logoSha
}

/** The parts of the scraped metadata the client reads; [logoSha] is the title drawn as artwork. */
@Serializable
data class ItemMetadata(val collection: CollectionRef? = null, val logoSha: String? = null)

/** The film series (TMDb collection) a movie belongs to. */
@Serializable
data class CollectionRef(val id: Long, val name: String)

/**
 * Where to skip in a work, for all of it ([seasonNumber] `null`) or one season. [creditsMs] is how
 * long the credits run before the end; all zeros removes the rule.
 */
@Serializable
data class SkipRule(
    val seasonNumber: Int? = null,
    val introStartMs: Int = 0,
    val introEndMs: Int = 0,
    val creditsMs: Int = 0,
)

@Serializable
internal data class FavoriteBody(val favorite: Boolean)

@Serializable
internal data class FavoriteState(val isFavorite: Boolean)

@Serializable
internal data class PlayedBody(val mediaFileId: String?, val isPlayed: Boolean)

@Serializable
data class CastMember(
    val name: String,
    val character: String? = null,
    val avatarSha256: String? = null,
    /** For [worksOf]; only [people] fills it in. */
    val personId: String? = null,
)

@Serializable
data class Season(
    val id: String,
    val seasonNumber: Int,
    val title: String? = null,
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
    /** The server sends `[year, day of year]`; `YYYY-MM-DD` is read too. */
    val airDate: JsonElement? = null,
    val primaryFileId: String? = null,
    val durationMs: Long? = null,
    val positionMs: Long = 0,
    val isPlayed: Boolean = false,
) {
    val airedOn: LocalDate? get() = airDate?.let(::readDate)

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
    val codecProfile: String? = null,
    val bitDepth: Int? = null,
    val dynamicRange: String? = null,
    val dvProfile: Int? = null,
    val isDefault: Boolean = false,
    val id: String = "",
) {
    /** Any kind of high dynamic range; the server names them `HDR10`, `HLG`, `DV HDR10` and so on. */
    val isHdr: Boolean get() = dvProfile != null || !dynamicRange.isNullOrBlank() && !dynamicRange.equals("SDR", ignoreCase = true)

    /**
     * `日语 · AAC · 5.1`, with the track's own title in place of the language when it has one; a
     * title that is just the release's file name says nothing and is left out.
     */
    val label: String
        get() = listOfNotNull(
            title?.trim()?.takeIf { it.isNotEmpty() && !looksLikeFileName(it) } ?: languageName(language),
            codecLabel(codecName),
            channels?.let(::channelLayout),
        ).joinToString(" · ").ifEmpty { "音轨 $streamIndex" }

    /** A picture track's codec, size, frame rate, depth and dynamic range, each left out when unknown. */
    val pictureFacts: List<String>
        get() = listOfNotNull(
            listOfNotNull(codecLabel(codecName), codecProfile?.trim()?.takeIf { it.isNotEmpty() }).joinToString(" ").ifEmpty { null },
            if (width != null && height != null) "$width × $height" else null,
            frameRate?.takeIf { it > 0 }?.let { frameRate(it) + " FPS" },
            bitDepth?.takeIf { it > 0 }?.let { "$it bit" },
            dynamicRange?.trim()?.takeIf { it.isNotEmpty() }?.uppercase(Locale.ROOT),
            dvProfile?.let { "Dolby Vision P$it" },
        )
}

private val LANGUAGES = mapOf(
    "zh" to "中文", "chi" to "中文", "zho" to "中文", "cmn" to "普通话", "yue" to "粤语",
    "ja" to "日语", "jpn" to "日语", "en" to "英语", "eng" to "英语",
    "ko" to "韩语", "kor" to "韩语", "fr" to "法语", "fre" to "法语", "fra" to "法语",
    "de" to "德语", "ger" to "德语", "deu" to "德语", "es" to "西班牙语", "spa" to "西班牙语",
    "ru" to "俄语", "rus" to "俄语", "th" to "泰语", "tha" to "泰语",
)

private val CODECS = mapOf(
    "subrip" to "SRT", "srt" to "SRT", "ass" to "ASS", "ssa" to "SSA", "webvtt" to "WebVTT",
    "mov_text" to "TX3G", "hdmv_pgs_subtitle" to "PGS", "dvd_subtitle" to "VobSub", "dvb_subtitle" to "DVB",
    "eac3" to "E-AC3", "ac3" to "AC3", "truehd" to "TrueHD", "dts" to "DTS", "aac" to "AAC",
    "h264" to "H.264", "hevc" to "HEVC", "av1" to "AV1", "vp9" to "VP9", "mpeg2video" to "MPEG-2",
    "flac" to "FLAC", "opus" to "Opus", "mp3" to "MP3", "vorbis" to "Vorbis",
)

private fun codecLabel(codec: String): String? =
    codec.trim().lowercase().takeIf { it.isNotEmpty() }?.let { CODECS[it] ?: it.uppercase() }

/** `Spectre.2015.2160p.BluRay.REMUX…`: no spaces, dotted, long. */
private fun looksLikeFileName(title: String): Boolean =
    title.length > 20 && ' ' !in title && title.count { it == '.' } >= 2

fun languageName(code: String?): String? {
    val key = code?.lowercase()?.substringBefore('-')?.takeIf { it.isNotBlank() && it != "und" } ?: return null
    return LANGUAGES[key] ?: Locale.forLanguageTag(key).getDisplayLanguage(Locale.SIMPLIFIED_CHINESE).ifBlank { key }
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

/** `24分钟`, `2小时6分钟`. */
fun runningTime(seconds: Long): String {
    val minutes = ((seconds + 30) / 60).coerceAtLeast(1)
    return if (minutes < 60) "${minutes}分钟" else if (minutes % 60 == 0L) "${minutes / 60}小时" else "${minutes / 60}小时${minutes % 60}分钟"
}

fun chineseDate(date: LocalDate): String = "${date.year}年${date.monthValue}月${date.dayOfMonth}日"

/** A `time::Date` as the server writes it, `[year, day of year]`, or an ISO date string. */
internal fun readDate(json: JsonElement): LocalDate? = runCatching {
    when (json) {
        is JsonArray -> LocalDate.ofYearDay(json[0].jsonPrimitive.int, json[1].jsonPrimitive.int)
        is JsonPrimitive -> LocalDate.parse(json.content.take(10))
        else -> null
    }
}.getOrNull()

/** `23.976`, `24`, `29.97`. */
fun frameRate(fps: Double): String =
    String.format(Locale.ROOT, "%.3f", fps).trimEnd('0').trimEnd('.')

/** `803M`, `4.2G`, in binary units like file managers on Android. */
fun fileSize(bytes: Long): String {
    val mib = bytes / (1024.0 * 1024.0)
    return if (mib < 1024) "${mib.roundToLong().coerceAtLeast(1)}M" else String.format(Locale.ROOT, "%.1fG", mib / 1024)
}

/** `1:30` or `1:02:03` for a duration; empty for zero, so an unset field stays blank. */
fun formatClock(ms: Int): String {
    if (ms <= 0) return ""
    val total = (ms + 500) / 1000
    val (h, m, sec) = Triple(total / 3600, total / 60 % 60, total % 60)
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** Reads `h:mm:ss`, `m:ss` or plain seconds (either colon); blank is zero, nonsense is `null`. */
fun parseClock(text: String): Int? {
    val raw = text.trim()
    if (raw.isEmpty()) return 0
    val parts = raw.split(':', '：').map { it.trim() }
    if (parts.size > 3 || parts.any { it.toDoubleOrNull()?.takeIf { v -> v >= 0 && it.all { c -> c.isDigit() || c == '.' } } == null }) {
        return null
    }
    val seconds = parts.fold(0.0) { acc, p -> acc * 60 + p.toDouble() }
    return (seconds * 1000).toLong().coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
}
