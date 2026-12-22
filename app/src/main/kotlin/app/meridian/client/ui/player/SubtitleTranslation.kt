package app.meridian.client.ui.player

import android.os.SystemClock
import android.util.LruCache
import app.meridian.client.api.SubtitleTranslator
import app.meridian.client.api.TranslationException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Translates one subtitle track on the device's own connection, ahead of playback: lines up to
 * the chosen minutes ahead, nearest first, so each is ready before it shows. A track inside the
 * file can only be read as far as the player has buffered. Runs on the main thread, where the
 * player is; the requests themselves suspend.
 */
internal class SubtitleTranslation(
    private val translator: SubtitleTranslator,
    private val settings: AiSettings,
    private val title: String,
    private val source: () -> TimedLines?,
    private val position: () -> Long,
    /** Shared by every playback, so going back or watching again costs nothing. */
    private val cache: LruCache<String, String>,
    private val onArrived: () -> Unit,
    private val onTrouble: (String) -> Unit,
) {
    private val busy = HashSet<String>()
    private var running = 0
    private var job: Job? = null
    private var failures = 0
    private var pausedUntil = 0L

    /** The translation of [text], or `null` while there is none. */
    fun of(text: String): String? = cache.get(key(text))?.takeIf { it != text }

    /** Translations of the lines showing at [positionMs]. */
    fun at(positionMs: Long): List<String> = source()?.at(positionMs).orEmpty().mapNotNull(::of)

    fun start(scope: CoroutineScope) {
        job = scope.launch {
            coroutineScope {
                while (true) {
                    while (running < MAX_REQUESTS) {
                        if (SystemClock.elapsedRealtime() < pausedUntil) break
                        val now = position()
                        val lines = source()?.between(now - BEHIND_MS, now + settings.aheadMinutes * 60_000L).orEmpty()
                        val batch = nextBatch(lines, now) { cache.get(key(it)) != null || it in busy }
                        if (batch.isEmpty()) break
                        busy += batch
                        running++
                        launch { translate(batch, contextOf(batch.first(), lines)) }
                    }
                    delay(PLAN_EVERY_MS)
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
    }

    private suspend fun translate(batch: List<String>, before: List<String>) {
        try {
            val translated = translator.translate(batch, settings.language, title, before)
            batch.forEachIndexed { i, line -> cache.put(key(line), translated[i].ifBlank { line }) }
            failures = 0
            onArrived()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val status = (e as? TranslationException)?.status ?: 0
            if (failures == 0) onTrouble("字幕翻译失败：" + ((e as? TranslationException)?.message ?: "连不上模型服务"))
            failures++
            // Wrong settings do not mend themselves; anything else may, so try again ever later.
            pausedUntil = if (status in WRONG_SETTINGS) {
                Long.MAX_VALUE
            } else {
                SystemClock.elapsedRealtime() + (2_000L shl failures.coerceAtMost(5))
            }
        } finally {
            busy -= batch.toSet()
            running--
        }
    }

    private fun key(text: String) = "${settings.language}\n${settings.model}\n$text"

    private companion object {
        const val PLAN_EVERY_MS = 400L
        const val BEHIND_MS = 5_000L
        val WRONG_SETTINGS = setOf(400, 401, 403, 404)
    }
}

/** At once; one more than needed, so an urgent batch need not wait for a large one. */
private const val MAX_REQUESTS = 2
private const val SOON_MS = 20_000L
private const val SMALL_BATCH = 8
private const val LARGE_BATCH = 24

/**
 * What to translate next out of [lines], in order of time: the nearest lines not yet [settled].
 * A few at a time when the first is due soon, as short requests answer sooner; otherwise many at
 * once, and none until enough have gathered, or a buffer growing line by line would send each alone.
 */
internal fun nextBatch(lines: List<TimedLine>, positionMs: Long, settled: (String) -> Boolean): List<String> {
    val waiting = lines.filter { line -> line.endMs > positionMs && line.text.any(Char::isLetter) && !settled(line.text) }
        .distinctBy { it.text }
    val first = waiting.firstOrNull() ?: return emptyList()
    val soon = first.startMs - positionMs < SOON_MS
    if (!soon && waiting.size < SMALL_BATCH) return emptyList()
    return waiting.take(if (soon) SMALL_BATCH else LARGE_BATCH).map { it.text }
}

/** The dialogue leading up to [text]. */
private fun contextOf(text: String, lines: List<TimedLine>): List<String> =
    lines.takeWhile { it.text != text }.takeLast(3).map { it.text }
