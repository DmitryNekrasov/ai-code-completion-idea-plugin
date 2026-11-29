package com.aicc.aicodecompletionideaplugin.status

/** What the last completion request revealed about the Ollama server. */
sealed interface ServerStatus {
    data object Unknown : ServerStatus
    data object Ok : ServerStatus

    sealed interface Failure : ServerStatus
    data class InvalidUrl(val serverUrl: String) : Failure
    data class Unreachable(val serverUrl: String) : Failure
    data class ConnectionFailed(val reason: String) : Failure
    data class ModelNotFound(val model: String) : Failure
    data class ModelLacksFim(val model: String) : Failure
    data object Timeout : Failure
    data class HttpError(val statusCode: Int) : Failure
    data object UnexpectedResponse : Failure

    /** An error that the server explained with [message]. */
    data class Error(val message: String) : Failure
}
