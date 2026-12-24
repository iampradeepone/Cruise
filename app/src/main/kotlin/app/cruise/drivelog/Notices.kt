package app.cruise.drivelog

/**
 * The open-source parts Cruise ships with, and where each one's licence text is in the app's
 * assets. Names are the projects' own, so they are not translated.
 *
 * To check the list against the build: `./gradlew :app:dependencies --configuration
 * releaseRuntimeClasspath`, and each library's licence in its published POM.
 */
enum class Notice(
    val title: String,
    val licence: String,
    /** Files under `assets/licenses/`, shown one after another. */
    val files: List<String>,
    /** What else the entry covers, for the groups that share one licence. */
    val covers: String? = null,
    /** Shown instead of a text, for parts that are not open source. */
    val link: String? = null,
) {
    Overpass("Overpass", OFL, listOf("ofl-overpass.txt")),
    Barlow("Barlow Condensed", OFL, listOf("ofl-barlow-condensed.txt")),
    MapLibre(
        "MapLibre Native", "BSD 2-Clause, with the licences of its parts",
        listOf("maplibre-android.txt"),
    ),
    Gestures("MapLibre Android Gestures", "BSD 2-Clause", listOf("maplibre-gestures.txt")),
    Apache(
        "Android Jetpack, Kotlin and others", "Apache License 2.0", listOf("apache-2.0.txt"),
        covers = "AndroidX (Activity, Core, Compose, Lifecycle, Room, SQLite, WorkManager and the libraries they use), " +
            "the Kotlin standard library, kotlinx.coroutines, kotlinx.serialization, OkHttp, Okio, Timber, Gson, " +
            "MapLibre GeoJSON and Turf, Guava ListenableFuture, JSpecify and JetBrains Annotations.",
    ),
    PlayServices(
        "Google Play services", "Google's Android SDK terms", emptyList(),
        covers = "Location readings come from Google Play services, which is not open source.",
        link = "https://developer.android.com/studio/terms",
    ),
    ;

    companion object {
        fun of(name: String) = entries.firstOrNull { it.name == name }
    }
}

private const val OFL = "SIL Open Font License 1.1"

/** One piece of a licence text, as shown. */
data class LicencePart(val kind: Kind, val text: String = "", val mark: String = "") {
    enum class Kind { Heading, Text, Item, Rule }
}

/**
 * Licence files are wrapped at about 72 characters for a terminal. On a phone that leaves ragged
 * lines, so the lines of each paragraph are joined again, and the text is read into parts:
 * - a heading: a short line in capitals on its own ("PREAMBLE"), or a short line between two
 *   separator lines ("SIL OPEN FONT LICENSE Version 1.1 - 26 February 2007");
 * - an item: a paragraph that starts with a bullet, "(a)", "1." or "2.1", kept apart from its mark;
 * - a rule, for a separator line;
 * - text, for the rest. A "URL:" or "License:" line keeps its own line inside its paragraph.
 */
fun licenceParts(text: String): List<LicencePart> {
    val lines = text.replace("\r\n", "\n").lines().map { it.trim() }
    val raw = mutableListOf<LicencePart>()
    val now = StringBuilder()
    fun end() {
        if (now.isNotBlank()) raw += part(now.toString().trim())
        now.clear()
    }
    lines.forEachIndexed { i, line ->
        when {
            line.isEmpty() -> end()
            isRule(line) -> { end(); raw += LicencePart(LicencePart.Kind.Rule) }
            now.isEmpty() && shouty(line) && (line.length <= 30 || !shouty(lines.getOrNull(i + 1).orEmpty())) ->
                raw += LicencePart(LicencePart.Kind.Heading, line)
            STARTS_ITEM.containsMatchIn(line) -> { end(); now.append(line) }
            now.isNotEmpty() && OWN_LINE.containsMatchIn(line) -> now.append('\n').append(line)
            else -> {
                if (now.isNotEmpty()) now.append(' ')
                now.append(line)
            }
        }
    }
    end()
    // A short line between two rules is a title; the rules around it go.
    val out = mutableListOf<LicencePart>()
    var i = 0
    while (i < raw.size) {
        val p = raw[i]
        val boxed = p.kind == LicencePart.Kind.Text && '\n' !in p.text && p.text.length <= 70 &&
            raw.getOrNull(i - 1)?.kind == LicencePart.Kind.Rule && raw.getOrNull(i + 1)?.kind == LicencePart.Kind.Rule
        if (boxed) {
            if (out.lastOrNull()?.kind == LicencePart.Kind.Rule) out.removeAt(out.lastIndex)
            out += p.copy(kind = LicencePart.Kind.Heading)
            i += 2
            continue
        }
        // No rule first, last, twice in a row or straight after a heading.
        val skip = p.kind == LicencePart.Kind.Rule &&
            (out.isEmpty() || out.last().kind == LicencePart.Kind.Rule || out.last().kind == LicencePart.Kind.Heading)
        if (!skip) out += p
        i++
    }
    while (out.lastOrNull()?.kind == LicencePart.Kind.Rule) out.removeAt(out.lastIndex)
    return out
}

/** "PREAMBLE" reads as "Preamble"; a heading with any small letters is left as written. */
fun headingText(text: String): String =
    if (text.any { it.isLowerCase() }) text else text.lowercase().replaceFirstChar { it.uppercase() }

private fun part(text: String): LicencePart {
    val m = STARTS_ITEM.find(text) ?: return LicencePart(LicencePart.Kind.Text, text)
    val mark = m.value.trim().let { if (it == "*" || it == "-" || it == "•") "•" else it }
    return LicencePart(LicencePart.Kind.Item, text.substring(m.range.last + 1).trim(), mark)
}

private fun isRule(line: String) = line.all { it == '-' || it == '=' || it == '—' || it == ' ' }

/** A line with letters, all of them capitals. */
private fun shouty(line: String) = line.length <= 70 && line.any { it.isLetter() } && line.none { it.isLowerCase() }

/** A bullet, "(a)", "1." or "2.1" at the start of a line. */
private val STARTS_ITEM = Regex("""^([*•\-]\s|\(\w{1,3}\)\s|\d+(\.\d+)*\.?\s)""")

/** Lines that keep their own line inside a paragraph. */
private val OWN_LINE = Regex("""^(URL|License):\s""")
