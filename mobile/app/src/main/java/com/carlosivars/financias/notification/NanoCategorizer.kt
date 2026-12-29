package com.carlosivars.financias.notification

import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation

/**
 * Clasificación con Gemini Nano en el propio dispositivo (ML Kit Prompt API).
 * AICore solo permite inferencia con la app en primer plano.
 */
class NanoCategorizer : AutoCloseable {

    enum class Status { AVAILABLE, DOWNLOADABLE, DOWNLOADING, UNAVAILABLE }

    private val model = Generation.getClient()

    suspend fun status(): Status = when (model.checkStatus()) {
        FeatureStatus.AVAILABLE -> Status.AVAILABLE
        FeatureStatus.DOWNLOADABLE -> Status.DOWNLOADABLE
        FeatureStatus.DOWNLOADING -> Status.DOWNLOADING
        else -> Status.UNAVAILABLE
    }

    suspend fun download(onBytes: (Long) -> Unit) {
        model.download().collect { event ->
            when (event) {
                is DownloadStatus.DownloadProgress -> onBytes(event.totalBytesDownloaded)
                is DownloadStatus.DownloadFailed -> throw event.e
                else -> Unit
            }
        }
    }

    /** Respuesta literal del modelo, para poder ver también cuándo se sale de la lista. */
    suspend fun ask(merchant: String, categories: List<String>): String {
        val prompt = """
            Clasificas gastos de una persona que vive en España.
            Categorías permitidas: ${categories.joinToString(", ")}.
            Si el nombre no permite saber qué se compró, responde DUDA.
            Responde solo con el nombre exacto de una categoría o con DUDA.

            Comercio: $merchant
            Categoría:
        """.trimIndent()
        return model.generateContent(prompt).candidates.firstOrNull()?.text?.trim().orEmpty()
    }

    override fun close() = model.close()
}
