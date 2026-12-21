package com.morogoyo.ideavault.core.ai

sealed class ProviderResult<out T> {
    data class Available<T>(val value: T) : ProviderResult<T>()
    data class Unavailable(val reason: String) : ProviderResult<Nothing>()
}

fun interface SpeechToTextProvider {
    suspend fun transcribe(audioBytes: ByteArray): ProviderResult<String>
}

fun interface HandwritingOcrProvider {
    suspend fun recognize(inkBytes: ByteArray): ProviderResult<String>
}

fun interface EmbeddingProvider {
    suspend fun embed(text: String): ProviderResult<FloatArray>
}

data class ProjectSuggestion(
    val projectId: String,
    val label: String,
    val confidence: Double,
    val ideaId: String = "",
    val reason: String = "",
)

fun interface ProjectSuggestionProvider {
    suspend fun suggest(ideaText: String): List<ProjectSuggestion>
}

object UnavailableSpeechToText : SpeechToTextProvider {
    override suspend fun transcribe(audioBytes: ByteArray): ProviderResult<String> =
        ProviderResult.Unavailable("on-device speech model is not installed")
}

object UnavailableHandwritingOcr : HandwritingOcrProvider {
    override suspend fun recognize(inkBytes: ByteArray): ProviderResult<String> =
        ProviderResult.Unavailable("on-device handwriting model is not installed")
}

object UnavailableEmbedding : EmbeddingProvider {
    override suspend fun embed(text: String): ProviderResult<FloatArray> =
        ProviderResult.Unavailable("on-device embedding model is not installed")
}

object OfflineSpeechToText : SpeechToTextProvider {
    override suspend fun transcribe(audioBytes: ByteArray): ProviderResult<String> =
        ProviderResult.Unavailable("offline: transcription queued until a model is available")
}
