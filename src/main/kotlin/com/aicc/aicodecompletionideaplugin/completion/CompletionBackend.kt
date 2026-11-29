package com.aicc.aicodecompletionideaplugin.completion

import com.aicc.aicodecompletionideaplugin.status.ServerStatus

data class ModelEndpoint(val serverUrl: String, val model: String)

/** Raw model output. [doneReason] is Ollama's `done_reason`, or null when the client stopped reading early. */
data class Generation(val text: String, val doneReason: String?)

interface CompletionBackend {
    /**
     * Starts what [generate] needs and what must not be cancelled together with a request, such as loading the model.
     * Called before every [generate], so it returns at once.
     */
    fun warmUp(endpoint: ModelEndpoint) {}

    /**
     * Generates the text between the prefix and the suffix of [context].
     *
     * @param isEnough called with the text generated so far; returning `true` stops the generation.
     * @throws BackendException when the server cannot produce a completion.
     */
    suspend fun generate(
        endpoint: ModelEndpoint,
        context: CompletionContext,
        isEnough: (CharSequence) -> Boolean,
    ): Generation
}

class BackendException(val failure: ServerStatus.Failure, cause: Throwable? = null) :
    Exception(failure.toString(), cause)
