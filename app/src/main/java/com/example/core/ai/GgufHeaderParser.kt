package com.example.core.ai

import com.example.domain.model.GgufHeaderInfo
import java.io.DataInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Genuine binary GGUF v1/v2/v3 header parser.
 * Reads magic bytes ("GGUF" = 0x46554747), version, tensor count, KV count,
 * and attempts to extract general.architecture & general.name metadata strings.
 */
object GgufHeaderParser {
    private const val GGUF_MAGIC = 0x46554747 // "GGUF" little-endian
    private const val GGUF_TYPE_UINT8 = 0
    private const val GGUF_TYPE_INT8 = 1
    private const val GGUF_TYPE_UINT16 = 2
    private const val GGUF_TYPE_INT16 = 3
    private const val GGUF_TYPE_UINT32 = 4
    private const val GGUF_TYPE_INT32 = 5
    private const val GGUF_TYPE_FLOAT32 = 6
    private const val GGUF_TYPE_BOOL = 7
    private const val GGUF_TYPE_STRING = 8
    private const val GGUF_TYPE_ARRAY = 9
    private const val GGUF_TYPE_UINT64 = 10
    private const val GGUF_TYPE_INT64 = 11
    private const val GGUF_TYPE_FLOAT64 = 12

    fun parse(input: InputStream, fileSizeBytes: Long): GgufHeaderInfo {
        return try {
            val dis = DataInputStream(input)
            val header = ByteArray(24)
            var offset = 0
            while (offset < header.size) {
                val read = dis.read(header, offset, header.size - offset)
                if (read <= 0) {
                    return GgufHeaderInfo(
                        isValid = false,
                        fileSizeBytes = fileSizeBytes,
                        error = "File truncated before GGUF header (read $offset bytes)."
                    )
                }
                offset += read
            }

            val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val magic = bb.int
            if (magic != GGUF_MAGIC) {
                return GgufHeaderInfo(
                    isValid = false,
                    fileSizeBytes = fileSizeBytes,
                    error = "Invalid magic bytes (0x${magic.toUInt().toString(16)}). Expected GGUF (0x46554747)."
                )
            }
            val version = bb.int
            if (version !in 1..3) {
                return GgufHeaderInfo(
                    isValid = false,
                    version = version,
                    fileSizeBytes = fileSizeBytes,
                    error = "Unsupported GGUF version: v$version (supported: v1–v3)."
                )
            }

            val tensorCount = if (version == 1) bb.int.toLong() else bb.long
            val kvCount = if (version == 1) bb.int.toLong() else bb.long

            var arch = ""
            var name = ""
            var quantization = ""
            var sizeLabel = ""
            // Safely scan first up to 48 KV entries for general.* metadata
            val scanLimit = kvCount.coerceAtMost(48L).toInt()
            runCatching {
                repeat(scanLimit) {
                    val key = readGgufString(dis, version)
                    val valueType = readLeInt(dis)
                    when (key) {
                        "general.architecture" -> if (valueType == GGUF_TYPE_STRING) arch = readGgufString(dis, version) else skipValue(dis, valueType, version)
                        "general.name" -> if (valueType == GGUF_TYPE_STRING) name = readGgufString(dis, version) else skipValue(dis, valueType, version)
                        "general.size_label" -> if (valueType == GGUF_TYPE_STRING) sizeLabel = readGgufString(dis, version) else skipValue(dis, valueType, version)
                        "general.file_type" -> if (valueType == GGUF_TYPE_UINT32 || valueType == GGUF_TYPE_INT32) {
                            quantization = mapFileTypeToQuantization(readLeInt(dis))
                        } else {
                            skipValue(dis, valueType, version)
                        }
                        else -> skipValue(dis, valueType, version)
                    }
                    if (arch.isNotBlank() && name.isNotBlank() && quantization.isNotBlank() && sizeLabel.isNotBlank()) return@runCatching
                }
            }

            GgufHeaderInfo(
                isValid = true,
                version = version,
                tensorCount = tensorCount,
                kvCount = kvCount,
                architecture = arch,
                modelName = name,
                quantization = quantization,
                sizeLabel = sizeLabel,
                fileSizeBytes = fileSizeBytes,
            )
        } catch (e: Exception) {
            GgufHeaderInfo(
                isValid = false,
                fileSizeBytes = fileSizeBytes,
                error = "Failed to inspect GGUF header: ${e.message ?: "I/O error"}",
            )
        }
    }

    private fun readLeInt(dis: DataInputStream): Int {
        val b = ByteArray(4)
        dis.readFully(b)
        return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).int
    }

    private fun readLeLong(dis: DataInputStream): Long {
        val b = ByteArray(8)
        dis.readFully(b)
        return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).long
    }

    private fun readGgufString(dis: DataInputStream, version: Int): String {
        val len = if (version == 1) readLeInt(dis).toLong() else readLeLong(dis)
        require(len in 0L..8192L) { "GGUF string length out of bounds: $len" }
        val bytes = ByteArray(len.toInt())
        dis.readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    private fun skipValue(dis: DataInputStream, type: Int, version: Int) {
        when (type) {
            GGUF_TYPE_UINT8, GGUF_TYPE_INT8, GGUF_TYPE_BOOL -> dis.skipBytes(1)
            GGUF_TYPE_UINT16, GGUF_TYPE_INT16 -> dis.skipBytes(2)
            GGUF_TYPE_UINT32, GGUF_TYPE_INT32, GGUF_TYPE_FLOAT32 -> dis.skipBytes(4)
            GGUF_TYPE_UINT64, GGUF_TYPE_INT64, GGUF_TYPE_FLOAT64 -> dis.skipBytes(8)
            GGUF_TYPE_STRING -> readGgufString(dis, version)
            GGUF_TYPE_ARRAY -> {
                val elemType = readLeInt(dis)
                val count = if (version == 1) readLeInt(dis).toLong() else readLeLong(dis)
                if (count > 256L) throw IllegalStateException("Skipping huge array to stay bounded")
                repeat(count.toInt()) { skipValue(dis, elemType, version) }
            }
            else -> throw IllegalStateException("Unknown GGUF type $type")
        }
    }

    /** Maps standard llama.cpp LLAMA_FTYPE_* integers to human-readable quantization labels. */
    fun mapFileTypeToQuantization(fileType: Int): String = when (fileType) {
        0 -> "ALL_F32"
        1 -> "MOSTLY_F16"
        2 -> "Q4_0"
        3 -> "Q4_1"
        7 -> "Q8_0"
        8 -> "Q5_0"
        9 -> "Q5_1"
        10 -> "Q2_K"
        11 -> "Q3_K_S"
        12 -> "Q3_K_M"
        13 -> "Q3_K_L"
        14 -> "Q4_K_S"
        15 -> "Q4_K_M"
        16 -> "Q5_K_S"
        17 -> "Q5_K_M"
        18 -> "Q6_K"
        19 -> "IQ2_XXS"
        20 -> "IQ2_XS"
        21 -> "Q2_K_S"
        22 -> "IQ3_XS"
        23 -> "IQ3_XXS"
        24 -> "IQ1_S"
        25 -> "IQ4_NL"
        26 -> "IQ3_S"
        27 -> "IQ3_M"
        28 -> "IQ2_S"
        29 -> "IQ2_M"
        30 -> "IQ4_XS"
        31 -> "IQ1_M"
        32 -> "BF16"
        else -> "FTYPE_$fileType"
    }

    /** Common GGUF `general.architecture` identifiers supported by modern llama.cpp (SmolLM2 uses "llama"). */
    val SUPPORTED_ARCHITECTURES: Set<String> = setOf(
        "llama", "qwen2", "qwen2moe", "qwen3", "qwen3moe", "qwen3next",
        "gemma", "gemma2", "gemma3", "phi2", "phi3", "mistral", "mistral3",
        "smollm", "smollm2", "smollm3", "deepseek2", "command-r", "internlm2",
        "granite", "granitemoe", "olmo", "olmo2", "stablelm", "starcoder2", "gptneox",
    )

    fun isKnownSupportedArchitecture(arch: String): Boolean {
        if (arch.isBlank()) return true // unknown in header; let llama.cpp inspect fully
        return arch.trim().lowercase() in SUPPORTED_ARCHITECTURES
    }
}
