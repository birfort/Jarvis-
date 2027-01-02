package com.jarvis.app.music.imports

import com.jarvis.app.music.MultiSourceMusicRepository
import com.jarvis.app.music.MusicTrack
import kotlin.math.abs

/** Подбор трека через мультипоиск приложения. */
class TrackMatcher(private val repo: MultiSourceMusicRepository) {

    private val versions = listOf(
        "remix", "ремикс", "slowed", "sped up", "speed up", "nightcore", "reverb", "cover", "кавер",
        "karaoke", "караоке", "instrumental", "минус", "live", "8d", "1 hour", "10 hours", "час", "loop", "mashup"
    )

    private fun norm(s: String) = s.lowercase().replace('ё', 'е')
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    private fun core(title: String) = norm(title.replace(Regex("[(\\[].*?[)\\]]|\\bfeat\\.?.*", RegexOption.IGNORE_CASE), ""))
        .ifEmpty { norm(title) }

    suspend fun candidates(query: String): List<MusicTrack> =
        repo.search(query.trim(), limit = 8, record = false).tracks

    /** null — уверенного совпадения нет, решает пользователь. [relaxed] — повторный проход по ненайденным. */
    suspend fun match(e: ImportEntry, relaxed: Boolean = false): MusicTrack? {
        // мягкий проход ищет по очищенному названию: без скобок и «feat.»
        val query = if (relaxed) "${e.artist.substringBefore(',')} ${core(e.title)}" else "${e.artist} ${e.title}"
        return candidates(query)
            .mapNotNull { t -> score(e, t, relaxed)?.let { t to it } }
            .maxByOrNull { it.second }?.first
    }

    /** Другие версии для ручной замены: без фильтров, но похожие по названию — выше. */
    suspend fun alternatives(e: ImportEntry, currentId: String?): List<MusicTrack> {
        val want = core(e.title).split(' ').toSet()
        return candidates("${e.artist} ${e.title}")
            .filter { it.id != currentId }
            .sortedByDescending { t -> val full = " ${norm("${t.artist} ${t.title}")} "; want.count { " $it " in full } }
            .take(5)
    }

    private fun score(e: ImportEntry, t: MusicTrack, relaxed: Boolean): Int? {
        val want = core(e.title).split(' ').toSet()
        val full = " ${norm("${t.artist} ${t.title}")} "
        val hit = want.count { " $it " in full }
        if (if (relaxed) hit * 2 < want.size else hit * 3 < want.size * 2) return null
        var score = hit * 40 / want.size
        if (e.artist.isNotBlank()) {
            val artist = norm(e.artist).split(' ').filter { it.length > 1 }
            val found = artist.count { it in full }
            if (artist.isNotEmpty() && found == 0) return null
            if (artist.isNotEmpty()) score += found * 30 / artist.size
        }
        val wanted = " ${norm(e.title)} "
        val got = " ${norm(t.title)} "
        if (versions.any { (" $it " in got) != (" $it " in wanted) }) return null
        if (e.durationMs > 0) {
            if (t.durationMs > 0) {
                val diff = abs(e.durationMs - t.durationMs)
                if (diff > if (relaxed) 30_000 else 10_000) return null
                score += if (diff <= 5_000) 30 else 15
            }
        } else if (t.durationMs > 15 * 60_000) return null
        if (core(t.title) == core(e.title)) score += 15
        return score
    }
}
