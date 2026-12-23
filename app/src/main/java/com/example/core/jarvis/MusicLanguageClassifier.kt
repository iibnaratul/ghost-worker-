package com.example.core.jarvis

import java.util.Locale

enum class MusicLanguage(val folderName: String) {
    BANGLA("Bangla"),
    ENGLISH("English"),
    HINDI("Hindi"),
    UNKNOWN("Unknown"),
}

data class LanguageClassification(
    val language: MusicLanguage,
    val confidence: String, // HIGH, MEDIUM, LOW
    val reason: String,
)

/**
 * Honest, deterministic song language classifier for Bangla / English / Hindi / Unknown.
 * Order:
 * 1. Explicit metadata language tag (if available).
 * 2. Unicode script detection (Bengali script -> Bangla, Devanagari -> Hindi).
 * 3. Curated artist/title keyword hints on Latin script (MEDIUM confidence).
 * 4. Otherwise -> Unknown (LOW confidence; never guess-move).
 */
object MusicLanguageClassifier {

    private val banglaLatinKeywords = listOf(
        "bangla", "bengali", "rabindra", "nazrul", "lalon", "baul", "dhakai",
        "arijit bangla", "artcell", "warfaze", "nemesis", "shironamhin", "aurthohin",
        "james", "nagar baul", "ayub bachchu", "lrb", "tahsan", "habib wahid",
        "minar", "imran", "nancy", "pritom hasan", "arfin rumey", "balam",
        "anupam roy", "fossils", "rupam", "shreya bangla", "chirkutt", "meghdol",
        "ashik", "monir khan", "andrew kishore", "asif akbar", "runa laila",
        "sabina yasmin", "amar ", "tomar ", "bhalobasha", "valobasha", "tumi ",
        "kotha", "moner", "bristi", "jochon", "kobita", "priyotoma", "pakhi",
    )

    private val hindiLatinKeywords = listOf(
        "hindi", "bollywood", "arijit singh", "shreya ghoshal", "atif aslam",
        "sonu nigam", "kumar sanu", "udit narayan", "alka yagnik", "kishore kumar",
        "lata mangeshkar", "rafi", "ar rahman", "a.r. rahman", "pritam", "jubin nautiyal",
        "neha kakkar", "badshah", "yo yo honey", "honey singh", "diljit", "darshan raval",
        "armaan malik", "kk ", "mohit chauhan", "vishal mishra", "shankar mahadevan",
        "tum hi ho", "tera ", "mere ", "pyar", "ishq", "dil ", "mohabbat", "zindagi",
        "sajna", "sanam", "khuda", "bekhayali", "kesariya", "chaleya", "raataan",
    )

    private val englishStrongHints = listOf(
        "ed sheeran", "taylor swift", "the weeknd", "eminem", "drake", "billie eilish",
        "coldplay", "imagine dragons", "linkin park", "alan walker", "marshmello",
        "justin bieber", "dua lipa", "bruno mars", "adele", "shawn mendes", "charlie puth",
        "maroon 5", "onerepublic", "sia ", "rihanna", "beyonce", "kanye", "kendrick",
        "post malone", "harry styles", "katy perry", "lady gaga", "avicii", "chainsmokers",
        "official music video", "official audio", "lyric video", "english song", "acoustic version",
    )

    private val noiseWords = listOf(
        "snaptube", "mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "128k", "320k",
        "official", "video", "audio", "hd", "hq", "full", "song", "track", "remix",
    )

    fun classify(
        fileName: String,
        metaTitle: String? = null,
        metaArtist: String? = null,
        metaLanguage: String? = null,
    ): LanguageClassification {
        // 1. Metadata language tag (highest trust when populated)
        val langTag = metaLanguage?.trim()?.lowercase(Locale.US).orEmpty()
        if (langTag.isNotBlank()) {
            when {
                langTag in setOf("bn", "ben", "bangla", "bengali") ->
                    return LanguageClassification(MusicLanguage.BANGLA, "HIGH", "ID3 language='$metaLanguage'")
                langTag in setOf("hi", "hin", "hindi") ->
                    return LanguageClassification(MusicLanguage.HINDI, "HIGH", "ID3 language='$metaLanguage'")
                langTag in setOf("en", "eng", "english") ->
                    return LanguageClassification(MusicLanguage.ENGLISH, "HIGH", "ID3 language='$metaLanguage'")
            }
        }

        val combined = listOfNotNull(fileName, metaTitle, metaArtist)
            .joinToString(" ")
            .replace(Regex("[_\\-.()\\[\\]]+"), " ")
            .trim()

        // 2. Unicode script detection
        val hasBengali = combined.any { it in '\u0980'..'\u09FF' }
        val hasDevanagari = combined.any { it in '\u0900'..'\u097F' }
        if (hasBengali && !hasDevanagari) {
            return LanguageClassification(MusicLanguage.BANGLA, "HIGH", "Bengali script detected")
        }
        if (hasDevanagari && !hasBengali) {
            return LanguageClassification(MusicLanguage.HINDI, "HIGH", "Devanagari script detected")
        }

        // 3. Curated Latin hints (artist / explicit keyword)
        val lower = " ${combined.lowercase(Locale.US)} "
        val bnHit = banglaLatinKeywords.firstOrNull { lower.contains(it) }
        val hiHit = hindiLatinKeywords.firstOrNull { lower.contains(it) }
        val enHit = englishStrongHints.firstOrNull { lower.contains(it) }

        val hits = listOfNotNull(
            bnHit?.let { MusicLanguage.BANGLA to it },
            hiHit?.let { MusicLanguage.HINDI to it },
            enHit?.let { MusicLanguage.ENGLISH to it },
        )

        if (hits.size == 1) {
            val (lang, token) = hits.first()
            return LanguageClassification(lang, "MEDIUM", "Matched hint '${token.trim()}'")
        }
        if (hits.size > 1) {
            return LanguageClassification(MusicLanguage.UNKNOWN, "LOW", "Mixed language hints (${hits.joinToString { it.first.folderName }})")
        }

        // 4. Careful: do NOT guess English just because filename is Latin!
        val cleanedTokens = lower.split(Regex("\\s+"))
            .filter { it.length >= 2 && it !in noiseWords && !it.all { c -> c.isDigit() } }
        if (cleanedTokens.isEmpty()) {
            return LanguageClassification(MusicLanguage.UNKNOWN, "LOW", "No descriptive title/artist")
        }
        return LanguageClassification(MusicLanguage.UNKNOWN, "LOW", "Ambiguous Latin title — review or keep in Unknown")
    }
}
