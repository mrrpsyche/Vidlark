package app.vidlark

import java.util.concurrent.Callable
import java.util.concurrent.Executors

// Builds the Nightfall feed on the phone, from what you watched and searched.
fun nightfall(store: Store): List<Video> {
    val history = store.list("history")
    val searches = store.searches()
    val blocked = store.blocked()
    val subs = store.list("subs")

    // Finished and recent videos count more. Leaving at once counts against.
    val channels = mutableMapOf<String, Float>()
    val topics = mutableMapOf<String, Float>()
    history.take(40).forEachIndexed { index, v ->
        val progress = store.progress(v.url)
        val weight = when {
            store.enjoyed(v.url) -> 0.5f + if (progress > 0f) progress else 0.5f
            progress < 0.1f -> -0.7f
            else -> 0f
        } / (1f + index / 10f)
        channels[v.channel] = (channels[v.channel] ?: 0f) + weight
        words(v.title).forEach { topics[it] = (topics[it] ?: 0f) + weight }
    }
    searches.take(8).forEachIndexed { index, q ->
        words(q).forEach { topics[it] = (topics[it] ?: 0f) + 1f / (1f + index / 4f) }
    }

    // A different few each time, so the feed does not repeat itself.
    val seeds = history.filter { store.enjoyed(it.url) }.take(10).shuffled().take(3)
    val mine = (subs.map { it.title } + channels.filterValues { it > 0f }.keys)
        .distinct().filter { it.isNotEmpty() && it !in blocked && (channels[it] ?: 0f) >= 0f }
        .sortedByDescending { channels[it] ?: 0f }.take(6).shuffled().take(3)
    val known = subs.map { it.title }.toSet() + channels.keys
    val near = history.take(10).flatMap { store.related(it.url).orEmpty() }
        .map { it.channel }.filter { it.isNotEmpty() && it !in known && it !in blocked }
        .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
        .take(6).map { it.key }.shuffled().take(3)

    // The first group is familiar, the second your channels, the third new ones.
    val familiar: List<Callable<List<Video>>> = seeds.map { v ->
        Callable {
            store.related(v.url) ?: Youtube.related(v.url).also { store.saveRelated(v.url, it) }
        }
    } + searches.take(3).map { q -> Callable { Youtube.search(q) } }
    val yours: List<Callable<List<Video>>> = mine.map { name ->
        Callable {
            val sub = subs.firstOrNull { it.title == name }
            if (sub != null) Youtube.latest(sub.url)
            else Youtube.search(name).filter { it.channel == name }
        }
    }
    val fresh: List<Callable<List<Video>>> = near.map { name -> Callable { Youtube.search(name) } }

    // All requests run together.
    val pool = Executors.newFixedThreadPool(6)
    val done = try {
        pool.invokeAll((familiar + yours + fresh).map { job -> Callable { runCatching { job.call() } } })
            .map { it.get() }
    } finally { pool.shutdown() }
    if (done.isNotEmpty() && done.all { it.isFailure }) throw done.first().exceptionOrNull()!!

    val found = done.map { it.getOrDefault(emptyList()) }
    val related = found.take(seeds.size).flatten().groupingBy { it.url }.eachCount()
    val watched = history.map { it.url }.toSet()
    val used = mutableSetOf<String>()
    val perChannel = mutableMapOf<String, Int>()

    fun score(v: Video) = (channels[v.channel] ?: 0f).coerceIn(-3f, 3f) * 2 +
        words(v.title).sumOf { (topics[it] ?: 0f).coerceIn(-2f, 2f).toDouble() }.toFloat() +
        (related[v.url] ?: 0) * 3

    fun ranked(group: List<List<Video>>) = ArrayDeque(group.flatten().distinctBy { it.url }
        .filter { it.url !in watched && it.channel !in blocked && !isShort(it) }
        .sortedByDescending { score(it) })

    val a = ranked(found.take(familiar.size))
    val b = ranked(found.drop(familiar.size).take(yours.size))
    val c = ranked(found.drop(familiar.size + yours.size))

    // Each ten videos: five familiar, three from your channels, two new.
    val pattern = listOf(a, a, b, a, c, b, a, b, a, c)
    val mixed = mutableListOf<Video>()
    while (a.isNotEmpty() || b.isNotEmpty() || c.isNotEmpty()) {
        pattern.forEach { group ->
            while (group.isNotEmpty()) {
                val v = group.removeFirst()
                if (v.url in used || (perChannel[v.channel] ?: 0) >= 3) continue
                used.add(v.url)
                perChannel[v.channel] = (perChannel[v.channel] ?: 0) + 1
                mixed.add(v)
                break
            }
        }
    }

    // No topic fills the top: after four videos share a word, the rest wait.
    val seen = mutableMapOf<String, Int>()
    val (first, later) = mixed.partition { v ->
        val names = words(v.title)
        val fits = names.none { (seen[it] ?: 0) >= 4 }
        if (fits) names.forEach { seen[it] = (seen[it] ?: 0) + 1 }
        fits
    }
    return store.dropIgnored(first + later)
}
