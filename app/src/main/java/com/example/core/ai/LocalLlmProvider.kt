package com.example.core.ai

import com.example.domain.model.GgufHeaderInfo
import com.example.domain.model.LlamaDiagnosticConfig
import com.example.domain.model.ModelRuntimeState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Modular provider interface for local on-device LLM inference.
 * Allows swapping llama.cpp Qwen3-1.7B-Instruct with smaller GGUF models
 * or future local runtimes without modifying UI, planner, or workflows.
 */
interface LocalLlmProvider {
    val providerName: String
    val state: StateFlow<ModelRuntimeState>

    suspend fun inspectModel(uriString: String, displayName: String?): GgufHeaderInfo
    suspend fun configureModel(uriString: String, displayName: String?, contextLength: Int, threads: Int)
    fun updateDiagnosticConfig(config: LlamaDiagnosticConfig) {}
    suspend fun copyModelToInternalStorage(uriString: String, displayName: String): Result<String>
    suspend fun loadModel(): Result<Unit>
    suspend fun unloadModel(reason: String? = null)
    fun onMemoryPressure(critical: Boolean)
    fun generateStream(
        prompt: String,
        maxTokens: Int = 512,
        temperature: Float = 0.7f,
        topP: Float = 0.9f,
        topK: Int = 40,
        useChatTemplate: Boolean = true,
    ): Flow<String>
    fun cancelGeneration()
}
