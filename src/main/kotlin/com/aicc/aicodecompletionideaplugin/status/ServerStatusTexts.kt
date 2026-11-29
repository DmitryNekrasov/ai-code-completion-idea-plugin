package com.aicc.aicodecompletionideaplugin.status

import com.aicc.aicodecompletionideaplugin.AICCBundle
import com.intellij.openapi.util.text.StringUtil.escapeXmlEntities
import org.jetbrains.annotations.Nls

/** The status as a few words for the status bar. */
val ServerStatus.shortText: @Nls String
    get() = AICCBundle.message(
        when (this) {
            ServerStatus.Unknown -> "status.short.unknown"
            ServerStatus.Ok -> "status.short.ok"
            is ServerStatus.InvalidUrl -> "status.short.invalidUrl"
            is ServerStatus.Unreachable -> "status.short.unreachable"
            is ServerStatus.ModelNotFound -> "status.short.modelNotFound"
            is ServerStatus.ModelLacksFim -> "status.short.modelLacksFim"
            ServerStatus.Timeout -> "status.short.timeout"
            is ServerStatus.ConnectionFailed, is ServerStatus.HttpError, ServerStatus.UnexpectedResponse,
            is ServerStatus.Error -> "status.short.error"
        }
    )

/** What the status means and what to do about it, as an HTML fragment. */
val ServerStatus.description: @Nls String
    get() = when (this) {
        ServerStatus.Unknown -> AICCBundle.message("status.description.unknown")
        ServerStatus.Ok -> AICCBundle.message("status.description.ok")
        is ServerStatus.InvalidUrl -> AICCBundle.message("status.description.invalidUrl", escapeXmlEntities(serverUrl))
        is ServerStatus.Unreachable -> AICCBundle.message("status.description.unreachable", escapeXmlEntities(serverUrl))
        is ServerStatus.ConnectionFailed ->
            AICCBundle.message("status.description.connectionFailed", escapeXmlEntities(reason))
        is ServerStatus.ModelNotFound -> AICCBundle.message("status.description.modelNotFound", escapeXmlEntities(model))
        is ServerStatus.ModelLacksFim -> AICCBundle.message("status.description.modelLacksFim", escapeXmlEntities(model))
        ServerStatus.Timeout -> AICCBundle.message("status.description.timeout")
        // A string, so that MessageFormat doesn't group the digits.
        is ServerStatus.HttpError -> AICCBundle.message("status.description.httpError", statusCode.toString())
        ServerStatus.UnexpectedResponse -> AICCBundle.message("status.description.unexpectedResponse")
        is ServerStatus.Error -> AICCBundle.message("status.description.error", escapeXmlEntities(message))
    }
