package app.meridian.client.ui.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.text.Cue
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.text.CueDecoder
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.text.webvtt.WebvttParser
import java.util.concurrent.ConcurrentHashMap

/** One subtitle line and when it shows. */
data class TimedLine(val startMs: Long, val endMs: Long, val text: String)

/**
 * The dialogue of one subtitle track, read ahead of playback or all at once: what a second
 * subtitle track shows, and what a translation will work from. Safe to fill from the loading
 * thread while the player reads it.
 */
class TimedLines {
    private val lines = ArrayList<TimedLine>()
    private val seen = HashSet<Pair<Long, String>>()

    /** Lines met again after a seek are kept once. */
    @Synchronized
    fun add(more: Iterable<TimedLine>) {
        var unsorted = false
        for (line in more) {
            if (line.text.isBlank() || !seen.add(line.startMs to line.text)) continue
            if (lines.isNotEmpty() && lines.last().startMs > line.startMs) unsorted = true
            lines += line
        }
        if (unsorted) lines.sortBy { it.startMs }
    }

    /** Texts showing at [positionMs], in the order they started. */
    @Synchronized
    fun at(positionMs: Long): List<String> {
        // The last line starting at or before the position, then back over lines still showing.
        var lo = 0
        var hi = lines.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].startMs <= positionMs) lo = mid + 1 else hi = mid
        }
        val showing = ArrayList<String>(2)
        var i = lo - 1
        while (i >= 0 && lines[i].startMs >= positionMs - LONGEST_LINE_MS) {
            val line = lines[i]
            if (line.endMs > positionMs && line.text !in showing) showing.add(0, line.text)
            i--
        }
        return showing
    }

    /** Lines showing at any time in `[fromMs, toMs]`, by when they start. */
    @Synchronized
    fun between(fromMs: Long, toMs: Long): List<TimedLine> = lines.filter { it.endMs > fromMs && it.startMs <= toMs }

    @get:Synchronized
    val size: Int get() = lines.size

    companion object {
        /** Lines on screen longer than this are signs, not dialogue, and may be missed. */
        private const val LONGEST_LINE_MS = 60_000L
    }
}

/** Dialogue of [cues], one line per text; signs placed in the upper half are left out. */
internal fun CuesWithTiming.toLines(): List<TimedLine> {
    if (durationUs == C.TIME_UNSET) return emptyList()
    val start = startTimeUs / 1000
    val end = endTimeUs / 1000
    return cues.mapNotNull { cue ->
        val text = cue.text?.toString()?.trim()
        when {
            text.isNullOrEmpty() || cue.bitmap != null -> null
            cue.line != Cue.DIMEN_UNSET && cue.lineType == Cue.LINE_TYPE_FRACTION && cue.line < 0.5f -> null
            else -> TimedLine(start, end, text)
        }
    }
}

/** Adds the lines of a WebVTT file, as the server serves every sidecar, to [lines]. */
internal fun parseWebVtt(bytes: ByteArray, lines: TimedLines) {
    WebvttParser().parse(bytes, SubtitleParser.OutputOptions.allCues()) { lines.add(it.toLines()) }
}

/**
 * Collects the subtitle tracks inside the file as the player reads it, every one and not only
 * the one on screen: Media3 shows one text track at a time, so a second one, or one to translate,
 * is read from here. Tracks are keyed by their [Format.id].
 */
class TextTap {
    private val tracks = ConcurrentHashMap<String, TimedLines>()

    fun lines(formatId: String): TimedLines = tracks.getOrPut(formatId) { TimedLines() }

    fun clear() = tracks.clear()

    /** Wraps [delegate], whose extractors turn subtitles into cues while they read. */
    fun wrap(delegate: ExtractorsFactory): ExtractorsFactory = TappedExtractors(delegate, this)
}

private class TappedExtractors(private val delegate: ExtractorsFactory, private val tap: TextTap) : ExtractorsFactory {
    override fun createExtractors(): Array<Extractor> = delegate.createExtractors().tapped()

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
        delegate.createExtractors(uri, responseHeaders).tapped()

    // Passed on as they are: the player turns these on for the extractors it wraps.
    @OptIn(ExperimentalApi::class)
    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun experimentalSetTextTrackTranscodingEnabled(textTrackTranscodingEnabled: Boolean): ExtractorsFactory {
        delegate.experimentalSetTextTrackTranscodingEnabled(textTrackTranscodingEnabled)
        return this
    }

    override fun setSubtitleParserFactory(subtitleParserFactory: SubtitleParser.Factory): ExtractorsFactory {
        delegate.setSubtitleParserFactory(subtitleParserFactory)
        return this
    }

    // Passed on as they are: the player turns these on for the extractors it wraps.
    @OptIn(ExperimentalApi::class)
    override fun experimentalSetCodecsToParseWithinGopSampleDependencies(codecsToParseWithinGopSampleDependencies: Int): ExtractorsFactory {
        delegate.experimentalSetCodecsToParseWithinGopSampleDependencies(codecsToParseWithinGopSampleDependencies)
        return this
    }

    override fun setParseHagcMetadata(parseHagcMetadata: Boolean): ExtractorsFactory {
        delegate.setParseHagcMetadata(parseHagcMetadata)
        return this
    }

    private fun Array<Extractor>.tapped(): Array<Extractor> = Array(size) { TappedExtractor(this[it], tap) }
}

private class TappedExtractor(private val inner: Extractor, private val tap: TextTap) : Extractor {
    override fun sniff(input: ExtractorInput): Boolean = inner.sniff(input)

    override fun getSniffFailureDetails() = inner.sniffFailureDetails

    override fun init(output: ExtractorOutput) = inner.init(TappedOutput(output, tap))

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int = inner.read(input, seekPosition)

    override fun seek(position: Long, timeUs: Long) = inner.seek(position, timeUs)

    override fun release() = inner.release()

    override fun getUnderlyingImplementation(): Extractor = inner.underlyingImplementation
}

private class TappedOutput(private val inner: ExtractorOutput, private val tap: TextTap) : ExtractorOutput {
    override fun track(id: Int, type: Int): TrackOutput {
        val track = inner.track(id, type)
        return if (type == C.TRACK_TYPE_TEXT) TappedTrack(track, tap) else track
    }

    override fun endTracks() = inner.endTracks()

    override fun seekMap(seekMap: SeekMap) = inner.seekMap(seekMap)
}

/**
 * Passes everything on, and decodes the cue samples that Media3's extractors write once they
 * have parsed a subtitle sample.
 */
private class TappedTrack(private val inner: TrackOutput, private val tap: TextTap) : TrackOutput {
    private var lines: TimedLines? = null
    private var pending = ByteArray(0)
    private var pendingSize = 0
    private val decoder = CueDecoder()

    override fun format(format: Format) {
        lines = format.id?.takeIf { format.sampleMimeType == MimeTypes.APPLICATION_MEDIA3_CUES }?.let(tap::lines)
        pendingSize = 0
        inner.format(format)
    }

    override fun durationUs(durationUs: Long) = inner.durationUs(durationUs)

    override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
        if (lines == null || sampleDataPart != TrackOutput.SAMPLE_DATA_PART_MAIN) {
            return inner.sampleData(input, length, allowEndOfInput, sampleDataPart)
        }
        val chunk = ByteArray(length)
        val read = input.read(chunk, 0, length)
        if (read == C.RESULT_END_OF_INPUT) {
            if (allowEndOfInput) return C.RESULT_END_OF_INPUT
            throw java.io.EOFException()
        }
        keep(chunk, 0, read)
        inner.sampleData(ParsableByteArray(chunk, read), read, sampleDataPart)
        return read
    }

    override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
        if (lines != null && sampleDataPart == TrackOutput.SAMPLE_DATA_PART_MAIN) keep(data.data, data.position, length)
        inner.sampleData(data, length, sampleDataPart)
    }

    override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
        val target = lines
        if (target != null) {
            val end = pendingSize - offset
            val start = end - size
            if (start >= 0) {
                try {
                    target.add(decoder.decode(timeUs, pending, start, size).toLines())
                } catch (_: RuntimeException) {
                    // A sample that does not decode costs the second track a line, never the playback.
                }
            }
            pending.copyInto(pending, 0, end, pendingSize)
            pendingSize -= end
        }
        inner.sampleMetadata(timeUs, flags, size, offset, cryptoData)
    }

    private fun keep(bytes: ByteArray, from: Int, length: Int) {
        if (pendingSize + length > pending.size) pending = pending.copyOf(maxOf(pending.size * 2, pendingSize + length))
        bytes.copyInto(pending, pendingSize, from, from + length)
        pendingSize += length
    }
}
