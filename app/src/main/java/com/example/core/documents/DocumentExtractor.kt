package com.example.core.documents

import android.content.Context
import android.net.Uri
import com.example.domain.model.DocumentExtractionResult
import com.example.domain.model.ExtractionStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.StringReader
import java.util.Locale
import java.util.zip.InflaterInputStream
import java.util.zip.ZipInputStream

/**
 * Pure local offline document extraction engine for:
 * PDF (native stream parser + FlateDecode + /Encrypt detection),
 * DOCX (ZipInputStream + word/document.xml pull parser),
 * TXT, Markdown, CSV, JSON.
 *
 * Also performs deterministic extractive summarization, keyword/date/entity extraction,
 * and local keyword Q&A scoring without any network call or fake LLM output.
 */
class DocumentExtractor(private val context: Context) {

    private val stopwords = setOf(
        "the", "and", "for", "that", "this", "with", "from", "your", "have", "will",
        "are", "was", "were", "been", "being", "into", "about", "there", "their", "them",
        "they", "then", "than", "when", "what", "which", "while", "where", "would", "could",
        "should", "also", "more", "some", "such", "only", "over", "after", "before", "under",
        "between", "through", "during", "each", "most", "other", "very", "just", "like", "make",
        "made", "does", "done", "file", "data", "using", "used", "true", "false", "null",
    )

    private val supportedExtensions = setOf("txt", "md", "markdown", "csv", "json", "docx", "pdf", "log", "xml")

    fun isSupported(extension: String): Boolean = extension.lowercase(Locale.US) in supportedExtensions

    suspend fun extract(uriString: String, fileName: String, extension: String): DocumentExtractionResult =
        withContext(Dispatchers.IO) {
            val ext = extension.lowercase(Locale.US)
            if (ext !in supportedExtensions) {
                return@withContext DocumentExtractionResult(
                    status = ExtractionStatus.UNSUPPORTED,
                    text = "",
                    summary = "Unsupported document format (.$ext). Supported: PDF, DOCX, TXT, MD, CSV, JSON.",
                    keywords = emptyList(),
                    dates = emptyList(),
                    entities = emptyList(),
                    note = "Format .$ext skipped honestly.",
                )
            }

            try {
                val uri = Uri.parse(uriString)
                val maxBytes = 8 * 1024 * 1024 // 8MB extraction cap for memory safety on 8GB device
                val rawBytes = context.contentResolver.openInputStream(uri)?.use { readLimited(it, maxBytes) }
                    ?: return@withContext DocumentExtractionResult(
                        status = ExtractionStatus.ERROR,
                        text = "",
                        summary = "Could not open SAF input stream for $fileName.",
                        keywords = emptyList(),
                        dates = emptyList(),
                        entities = emptyList(),
                        note = "Stream unavailable or permission revoked.",
                    )

                when (ext) {
                    "pdf" -> analyzePdfBytes(rawBytes)
                    "docx" -> analyzeDocxBytes(rawBytes)
                    "csv" -> analyzeCsvText(String(rawBytes, Charsets.UTF_8))
                    "json" -> analyzeJsonText(String(rawBytes, Charsets.UTF_8))
                    else -> buildResult(
                        status = ExtractionStatus.EXTRACTED,
                        rawText = String(rawBytes, Charsets.UTF_8),
                        note = "Extracted as UTF-8 text (.$ext).",
                    )
                }
            } catch (e: Exception) {
                DocumentExtractionResult(
                    status = ExtractionStatus.ERROR,
                    text = "",
                    summary = "Extraction failed: ${e.message ?: "unexpected error"}",
                    keywords = emptyList(),
                    dates = emptyList(),
                    entities = emptyList(),
                    note = e.javaClass.simpleName,
                )
            }
        }

    fun analyzePlainText(rawText: String, note: String? = null): DocumentExtractionResult {
        return buildResult(ExtractionStatus.EXTRACTED, rawText, note)
    }

    internal fun analyzePdfBytes(bytes: ByteArray): DocumentExtractionResult {
        val latin = String(bytes, Charsets.ISO_8859_1)
        if (!latin.startsWith("%PDF-")) {
            return DocumentExtractionResult(
                status = ExtractionStatus.ERROR,
                text = "",
                summary = "File does not contain a valid %PDF- header.",
                keywords = emptyList(),
                dates = emptyList(),
                entities = emptyList(),
                note = "Invalid PDF magic bytes.",
            )
        }
        if (latin.contains("/Encrypt")) {
            return DocumentExtractionResult(
                status = ExtractionStatus.ENCRYPTED,
                text = "",
                summary = "Encrypted PDF detected (/Encrypt dictionary). Password-protected PDFs cannot be extracted.",
                keywords = emptyList(),
                dates = emptyList(),
                entities = emptyList(),
                note = "DRM/password encryption detected.",
            )
        }

        val extractedChunks = mutableListOf<String>()
        var searchPos = 0
        while (searchPos < bytes.size && extractedChunks.size < 400) {
            val streamMarker = findSequence(bytes, "stream".toByteArray(Charsets.ISO_8859_1), searchPos)
            if (streamMarker == -1) break
            var dataStart = streamMarker + 6
            if (dataStart < bytes.size && bytes[dataStart] == '\r'.code.toByte()) dataStart++
            if (dataStart < bytes.size && bytes[dataStart] == '\n'.code.toByte()) dataStart++

            val endMarker = findSequence(bytes, "endstream".toByteArray(Charsets.ISO_8859_1), dataStart)
            if (endMarker == -1) break

            val headerStart = (streamMarker - 240).coerceAtLeast(0)
            val dictSlice = String(bytes, headerStart, streamMarker - headerStart, Charsets.ISO_8859_1)
            val isFlate = dictSlice.contains("/FlateDecode")
            val isImage = dictSlice.contains("/Subtype /Image") || dictSlice.contains("/Subtype/Image")

            if (!isImage && endMarker > dataStart) {
                val sliceLen = (endMarker - dataStart).coerceAtMost(512 * 1024)
                val slice = bytes.copyOfRange(dataStart, dataStart + sliceLen)
                val decoded = if (isFlate) {
                    try {
                        InflaterInputStream(slice.inputStream()).use {
                            String(readLimited(it, 512 * 1024), Charsets.ISO_8859_1)
                        }
                    } catch (_: Exception) {
                        null
                    }
                } else {
                    String(slice, Charsets.ISO_8859_1)
                }
                if (decoded != null && (decoded.contains("BT") || decoded.contains("Tj") || decoded.contains("TJ"))) {
                    val text = extractPdfTextOperators(decoded)
                    if (text.isNotBlank()) extractedChunks.add(text)
                }
            }
            searchPos = endMarker + 9
        }

        val joined = extractedChunks.joinToString("\n").replace(Regex("\\s{2,}"), " ").trim()
        return if (joined.length < 20) {
            DocumentExtractionResult(
                status = ExtractionStatus.SCANNED_OR_EMPTY,
                text = joined,
                summary = "No selectable text stream found. This PDF may be scanned imagery, CID-font encoded, or compressed with unsupported filters.",
                keywords = emptyList(),
                dates = emptyList(),
                entities = emptyList(),
                note = "Pure-Kotlin PDF extractor handles uncompressed & FlateDecode text streams. Scanned PDFs require OCR.",
            )
        } else {
            buildResult(
                status = ExtractionStatus.PARTIAL,
                rawText = joined,
                note = "Extracted via local pure-Kotlin PDF stream parser (${extractedChunks.size} text stream(s)).",
            )
        }
    }

    internal fun analyzeDocxBytes(bytes: ByteArray): DocumentExtractionResult {
        var xmlContent: String? = null
        ZipInputStream(bytes.inputStream()).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                if (entry.name == "word/document.xml") {
                    xmlContent = String(readLimited(zis, 4 * 1024 * 1024), Charsets.UTF_8)
                    break
                }
                zis.closeEntry()
            }
        }
        val xml = xmlContent ?: return DocumentExtractionResult(
            status = ExtractionStatus.UNSUPPORTED,
            text = "",
            summary = "DOCX archive did not contain word/document.xml (may be encrypted or corrupted).",
            keywords = emptyList(),
            dates = emptyList(),
            entities = emptyList(),
            note = "Missing OOXML document payload.",
        )

        val sb = StringBuilder()
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setInput(StringReader(xml))
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.TEXT -> sb.append(parser.text)
                XmlPullParser.END_TAG -> if (parser.name == "p" || parser.name == "tr") sb.append("\n")
            }
            event = parser.next()
        }
        return buildResult(
            status = ExtractionStatus.EXTRACTED,
            rawText = sb.toString().trim(),
            note = "Extracted via local OOXML (word/document.xml) parser.",
        )
    }

    private fun analyzeCsvText(raw: String): DocumentExtractionResult {
        val lines = raw.lines().filter { it.isNotBlank() }
        val header = lines.firstOrNull().orEmpty()
        val colCount = header.split(',').size
        val summary = "CSV dataset with ${lines.size} non-empty rows and ~$colCount columns. Header: ${header.take(120)}"
        val result = buildResult(ExtractionStatus.EXTRACTED, raw, "Structured CSV table ($colCount cols × ${lines.size} rows).")
        return result.copy(summary = summary)
    }

    private fun analyzeJsonText(raw: String): DocumentExtractionResult {
        val result = buildResult(ExtractionStatus.EXTRACTED, raw, "Structured JSON payload.")
        val keys = Regex("\"([a-zA-Z0-9_\\-]{2,32})\"\\s*:")
            .findAll(raw.take(20_000))
            .map { it.groupValues[1] }
            .distinct()
            .take(10)
            .toList()
        val summary = "JSON document (${raw.length} chars). Top keys: ${keys.joinToString(", ").ifBlank { "none detected" }}."
        return result.copy(summary = summary, keywords = (keys + result.keywords).distinct().take(12))
    }

    private fun buildResult(status: ExtractionStatus, rawText: String, note: String?): DocumentExtractionResult {
        val cleaned = rawText.replace(Regex("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]"), " ").trim()
        val clipped = cleaned.take(40_000)
        return DocumentExtractionResult(
            status = status,
            text = clipped,
            summary = extractiveSummary(clipped),
            keywords = extractKeywords(clipped),
            dates = extractDates(clipped),
            entities = extractEntities(clipped),
            note = note,
        )
    }

    fun extractiveSummary(text: String, maxSentences: Int = 3): String {
        if (text.isBlank()) return "Document contains no extractable text."
        val sentences = text
            .split(Regex("(?<=[.!?])\\s+|\\n{2,}"))
            .map { it.trim() }
            .filter { it.length in 24..360 }
        if (sentences.isEmpty()) return text.take(240).trim()

        val freq = termFrequencies(text)
        val scored = sentences.mapIndexed { idx, s ->
            val words = tokenize(s)
            val score = words.sumOf { freq[it] ?: 0 }.toDouble() / words.size.coerceAtLeast(1) +
                if (idx == 0) 0.5 else 0.0
            Triple(idx, s, score)
        }
        return scored
            .sortedByDescending { it.third }
            .take(maxSentences)
            .sortedBy { it.first }
            .joinToString(" ") { it.second }
    }

    fun extractKeywords(text: String, limit: Int = 10): List<String> {
        return termFrequencies(text)
            .entries
            .sortedByDescending { it.value }
            .take(limit)
            .map { it.key }
    }

    fun extractDates(text: String, limit: Int = 8): List<String> {
        val patterns = listOf(
            Regex("\\b20\\d{2}-(?:0[1-9]|1[0-2])-(?:0[1-9]|[12]\\d|3[01])\\b"),
            Regex("\\b(?:0?[1-9]|[12]\\d|3[01])/(?:0?[1-9]|1[0-2])/20\\d{2}\\b"),
            Regex("\\b(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*\\s+\\d{1,2},?\\s+20\\d{2}\\b", RegexOption.IGNORE_CASE),
        )
        return patterns
            .flatMap { p -> p.findAll(text).map { it.value.trim() }.toList() }
            .distinct()
            .take(limit)
    }

    fun extractEntities(text: String, limit: Int = 10): List<String> {
        val emails = Regex("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}").findAll(text).map { it.value }
        val urls = Regex("https?://[^\\s)\"'>]+").findAll(text).map { it.value.take(48) }
        val money = Regex("[$€£]\\s?\\d+(?:,\\d{3})*(?:\\.\\d{2})?").findAll(text).map { it.value }
        val proper = Regex("\\b[A-Z][a-z]+(?:\\s+[A-Z][a-z]+)+\\b").findAll(text).map { it.value }
        return (emails + urls + money + proper)
            .map { it.trim() }
            .filter { it.length >= 3 }
            .distinct()
            .take(limit)
            .toList()
    }

    fun answerQuestionDeterministically(question: String, documentText: String): String {
        val qTokens = tokenize(question).toSet()
        if (qTokens.isEmpty()) return "Provide specific keywords to locate matching passages."
        val sentences = documentText
            .split(Regex("(?<=[.!?])\\s+|\\n+"))
            .map { it.trim() }
            .filter { it.length >= 12 }
        val hits = sentences.map { s ->
            val overlap = tokenize(s).count { it in qTokens }
            s to overlap
        }.filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(3)

        return if (hits.isEmpty()) {
            "No exact keyword matches found in extracted text for: ${qTokens.joinToString(", ")}."
        } else {
            buildString {
                appendLine("DETERMINISTIC PASSAGE MATCHES (no LLM loaded):")
                hits.forEachIndexed { idx, (sentence, score) ->
                    appendLine("${idx + 1}. [hits=$score] $sentence")
                }
            }.trim()
        }
    }

    private fun tokenize(text: String): List<String> {
        return Regex("[a-zA-Z0-9]{3,}")
            .findAll(text.lowercase(Locale.US))
            .map { it.value }
            .filter { it !in stopwords && !it.all { c -> c.isDigit() } }
            .toList()
    }

    private fun termFrequencies(text: String): Map<String, Int> {
        val map = HashMap<String, Int>()
        for (token in tokenize(text)) {
            map[token] = (map[token] ?: 0) + 1
        }
        return map
    }

    private fun extractPdfTextOperators(stream: String): String {
        val out = StringBuilder()
        // Literal string operators: (text) Tj
        Regex("\\(([^()\\\\]*(?:\\\\.[^()\\\\]*)*)\\)\\s*Tj").findAll(stream).forEach { m ->
            out.append(unescapePdfString(m.groupValues[1])).append(' ')
        }
        // Array text operators: [(hello) -20 (world)] TJ
        Regex("\\[(.*?)]\\s*TJ", RegexOption.DOT_MATCHES_ALL).findAll(stream).forEach { m ->
            Regex("\\(([^()\\\\]*(?:\\\\.[^()\\\\]*)*)\\)").findAll(m.groupValues[1]).forEach { inner ->
                out.append(unescapePdfString(inner.groupValues[1]))
            }
            out.append(' ')
        }
        return out.toString()
    }

    private fun unescapePdfString(s: String): String {
        return s
            .replace("\\(", "(")
            .replace("\\)", ")")
            .replace("\\\\", "\\")
            .replace("\\n", "\n")
            .replace("\\r", " ")
            .replace("\\t", " ")
    }

    private fun findSequence(haystack: ByteArray, needle: ByteArray, startIndex: Int): Int {
        if (needle.isEmpty() || startIndex >= haystack.size) return -1
        outer@ for (i in startIndex..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun readLimited(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (total < maxBytes) {
            val read = input.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (read <= 0) break
            out.write(buf, 0, read)
            total += read
        }
        return out.toByteArray()
    }
}
