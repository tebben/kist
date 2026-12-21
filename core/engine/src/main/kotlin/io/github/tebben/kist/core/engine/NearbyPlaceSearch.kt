package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.GeoMath
import java.text.Normalizer

/**
 * A memory with coordinates that lies outside every known place: what a nearby search may rank.
 * Memories inside Home, Work and other known places are never listed, so a known place cannot flood results.
 */
data class LocatedMemory(
    val memoryId: Long,
    val latitude: Double,
    val longitude: Double,
    /** Offline and geocoder labels, e.g. `Gent, BE` or `Kerkstraat, Leidschendam, NL`. */
    val placeLabels: List<String> = emptyList()
)

/** A named point from a forward place lookup. */
data class NamedPoint(val name: String, val countryCode: String?, val latitude: Double, val longitude: Double)

/** Name to coordinates lookup, implemented offline by [OfflinePlaceIndex]. */
fun interface PlaceNameLookup {
    /** Every place whose name equals [name], case and accents ignored. */
    fun findByName(name: String): List<NamedPoint>
}

/**
 * A place named in a query and the memories around it, closest first.
 *
 * @property memoryIds memories within [radiusMeters] of the place, nearest first: an extra ranked list for fusion.
 * @property distances metres from the place for each id in [memoryIds].
 */
data class NearbyMatch(
    val placeName: String,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Double,
    val memoryIds: List<Long>,
    val distances: Map<Long, Double>
)

/**
 * Finds "near Den Haag" / "in de buurt van Gent" in a search query and ranks memories by distance to that place.
 *
 * Distance is only ever a boost, never a filter: the ids here are one more list for Reciprocal Rank Fusion, so
 * memories without GPS (typed notes, most PDFs) still rank on their words and meaning.
 *
 * To avoid confident wrong matches the place must:
 * - follow a location cue. Strong cues (`near`, `around`, `in de buurt van`, `omgeving`) accept any casing; weak
 *   ones (`in`, `at`, `bij`, `naar`) need a capitalised name, so `bij de Lidl` or `in best shape` stay plain text;
 * - resolve to coordinates, from the bundled GeoNames index or from the user's own place labels;
 * - have at least one of the user's memories within [RADIUS_M]. A shop name that happens to be a town on the
 *   other side of the world therefore does nothing.
 * Names of known places (Home, Work) never resolve: those stay out of search (ADR 0013).
 */
object NearbyPlaceSearch {
    const val RADIUS_M = 10_000.0
    const val MAX_HITS = 30

    /** Fusion weight of the nearby list next to the word, meaning and photo lists (each 1,0). */
    const val FUSION_WEIGHT = 1.0

    private const val MAX_NAME_WORDS = 4

    private val STRONG_CUES = listOf(
        "near", "nearby", "around", "close to", "near to", "in the area of", "in the neighbourhood of",
        "in the neighborhood of", "nabij", "vlakbij", "dichtbij", "rond", "rondom", "in de buurt van", "buurt van",
        "in de omgeving van", "omgeving", "omgeving van", "omstreken van", "regio"
    ).map { it.split(' ') }.sortedByDescending { it.size }

    private val WEAK_CUES = listOf("in", "at", "bij", "naar", "to", "from", "uit", "te", "op").map { listOf(it) }

    /** Dutch and English exonyms that the GeoNames list stores under another name. */
    private val ALIASES = mapOf(
        "den bosch" to "'s-hertogenbosch",
        "s-hertogenbosch" to "'s-hertogenbosch",
        "hertogenbosch" to "'s-hertogenbosch",
        "den haag" to "the hague",
        "'s-gravenhage" to "the hague",
        "s-gravenhage" to "the hague",
        "antwerpen" to "antwerp",
        "brussel" to "brussels",
        "bruxelles" to "brussels",
        "ghent" to "gent",
        "bruges" to "brugge",
        "luik" to "liege",
        "keulen" to "koln",
        "cologne" to "koln",
        "aken" to "aachen",
        "rijsel" to "lille",
        "oostende" to "ostend",
        "ypres" to "ieper",
        "namen" to "namur",
        "parijs" to "paris",
        "londen" to "london",
        "berlijn" to "berlin",
        "munchen" to "munich",
        "milaan" to "milan",
        "milano" to "milan",
        "venetie" to "venice",
        "venezia" to "venice",
        "firenze" to "florence",
        "praag" to "prague",
        "praha" to "prague",
        "wenen" to "vienna",
        "wien" to "vienna",
        "lissabon" to "lisbon",
        "lisboa" to "lisbon",
        "kopenhagen" to "copenhagen",
        "duinkerken" to "dunkirk",
        "new york" to "new york city"
    )

    /** True when [a] and [b] are the Dutch and English (or local) names of one place, e.g. `Berlijn` and `Berlin`. */
    fun isSamePlace(a: String, b: String): Boolean {
        val first = normalize(a)
        val second = normalize(b)
        return (ALIASES[first] ?: first) == (ALIASES[second] ?: second)
    }

    private val WORD = Regex("""[\p{L}\p{N}'’.\-]+""")

    fun match(
        query: String,
        located: List<LocatedMemory>,
        lookup: PlaceNameLookup?,
        knownPlaceNames: Collection<String> = emptyList(),
        radiusMeters: Double = RADIUS_M,
        maxHits: Int = MAX_HITS
    ): NearbyMatch? {
        if (located.isEmpty()) return null
        val known = knownPlaceNames.map(::normalize).toSet()
        for (candidate in mentions(query)) {
            val key = normalize(candidate)
            if (key in known) continue
            val resolved = resolve(key, located, lookup, radiusMeters) ?: continue
            return around(candidate.trim(), resolved, located, radiusMeters, maxHits)
        }
        return null
    }

    /** Place names the query may point at, longest first per cue, in query order. Not yet checked against any index. */
    fun mentions(query: String): List<String> {
        val words = WORD.findAll(query).map { it.value.trim('.', '-') }.filter { it.isNotEmpty() }.toList()
        val lower = words.map { it.lowercase() }
        val found = mutableListOf<String>()
        var i = 0
        while (i < words.size) {
            val strong = STRONG_CUES.firstOrNull { cue -> lower.startsWith(cue, i) }
            val cue = strong ?: WEAK_CUES.firstOrNull { cue -> lower.startsWith(cue, i) }
            if (cue == null) {
                i++
                continue
            }
            val start = i + cue.size
            for (size in minOf(MAX_NAME_WORDS, words.size - start) downTo 1) {
                val nameWords = words.subList(start, start + size)
                if (strong == null && !startsCapitalised(nameWords.last())) continue
                found += nameWords.joinToString(" ")
            }
            i = start
        }
        return found.distinct()
    }

    /** Lower case, accents and curly quotes folded, single spaces: `'S-Hertogenbosch` → `'s-hertogenbosch`. */
    fun normalize(name: String): String =
        Normalizer.normalize(name.trim().lowercase(), Normalizer.Form.NFD)
            .replace(Regex("""\p{Mn}+"""), "")
            .replace('’', '\'')
            .replace(Regex("""\s+"""), " ")

    private fun List<String>.startsWith(prefix: List<String>, at: Int): Boolean =
        at + prefix.size <= size && prefix.indices.all { this[at + it] == prefix[it] }

    private fun startsCapitalised(word: String): Boolean {
        val letters = word.removePrefix("'s-").removePrefix("’s-")
        return letters.firstOrNull { it.isLetter() }?.isUpperCase() == true
    }

    private fun resolve(
        key: String,
        located: List<LocatedMemory>,
        lookup: PlaceNameLookup?,
        radius: Double
    ): Pair<Double, Double>? {
        val name = ALIASES[key] ?: key
        val points = lookup?.findByName(name).orEmpty().map { it.latitude to it.longitude } +
            listOfNotNull(ownLabelCentre(key, located), ALIASES[key]?.let { ownLabelCentre(it, located) })
        // Several towns share a name (Breda, ES / IT / NL): the one the user actually has memories around wins.
        return points
            .map { point -> point to located.count { distance(point, it) <= radius } }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }
            ?.first
    }

    /** Median position of memories whose own place label names [key], e.g. `Leidschendam` in a geocoder street label. */
    private fun ownLabelCentre(key: String, located: List<LocatedMemory>): Pair<Double, Double>? {
        val named = located.filter { memory ->
            memory.placeLabels.any { label ->
                label.split(',').dropLast(1).ifEmpty { listOf(label) }.any { normalize(it) == key }
            }
        }
        if (named.isEmpty()) return null
        return median(named.map { it.latitude }) to median(named.map { it.longitude })
    }

    private fun around(
        name: String,
        centre: Pair<Double, Double>,
        located: List<LocatedMemory>,
        radius: Double,
        maxHits: Int
    ): NearbyMatch {
        val near = located
            .map { it.memoryId to distance(centre, it) }
            .filter { it.second <= radius }
            .sortedWith(compareBy<Pair<Long, Double>> { it.second }.thenBy { it.first })
            .take(maxHits)
        return NearbyMatch(
            placeName = name,
            latitude = centre.first,
            longitude = centre.second,
            radiusMeters = radius,
            memoryIds = near.map { it.first },
            distances = near.toMap()
        )
    }

    private fun distance(point: Pair<Double, Double>, memory: LocatedMemory): Double =
        GeoMath.distanceMeters(point.first, point.second, memory.latitude, memory.longitude)

    private fun median(values: List<Double>): Double {
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
    }
}
