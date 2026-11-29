package com.aicc.aicodecompletionideaplugin.completion

import com.aicc.aicodecompletionideaplugin.AICCBundle
import com.aicc.aicodecompletionideaplugin.stats.AICCStatistics
import com.intellij.codeInsight.inline.completion.DebouncedInlineCompletionProvider
import com.intellij.codeInsight.inline.completion.DefaultInlineCompletionInsertHandler
import com.intellij.codeInsight.inline.completion.InlineCompletionEvent
import com.intellij.codeInsight.inline.completion.InlineCompletionInsertEnvironment
import com.intellij.codeInsight.inline.completion.InlineCompletionInsertHandler
import com.intellij.codeInsight.inline.completion.InlineCompletionProviderID
import com.intellij.codeInsight.inline.completion.InlineCompletionProviderPresentation
import com.intellij.codeInsight.inline.completion.InlineCompletionRequest
import com.intellij.codeInsight.inline.completion.elements.InlineCompletionElement
import com.intellij.codeInsight.inline.completion.elements.InlineCompletionGrayTextElement
import com.intellij.codeInsight.inline.completion.suggestion.InlineCompletionSingleSuggestion
import com.intellij.codeInsight.inline.completion.suggestion.InlineCompletionSuggestion
import com.intellij.openapi.application.readAction
import com.intellij.openapi.project.Project
import javax.swing.JComponent
import javax.swing.JLabel
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

class AICCInlineCompletionProvider : DebouncedInlineCompletionProvider() {
    override val id = InlineCompletionProviderID(ID)

    override val providerPresentation = object : InlineCompletionProviderPresentation {
        override fun getTooltip(project: Project?): JComponent = JLabel(AICCBundle.message("provider.name"))
    }

    override val insertHandler: InlineCompletionInsertHandler = object : DefaultInlineCompletionInsertHandler() {
        override fun afterInsertion(environment: InlineCompletionInsertEnvironment, elements: List<InlineCompletionElement>) {
            super.afterInsertion(environment, elements)
            AICCStatistics.getInstance().onSuggestionAccepted()
        }
    }

    override suspend fun getDebounceDelay(request: InlineCompletionRequest): Duration = DEBOUNCE_DELAY_MS.milliseconds

    /**
     * Runs on the EDT inside the write action of the typed change, so it only looks at the characters around the
     * caret. Other events, such as paste or accepting a suggestion, don't trigger a request.
     */
    override fun isEnabled(event: InlineCompletionEvent): Boolean = when (event) {
        is InlineCompletionEvent.DocumentChange ->
            !event.editor.document.immutableCharSequence.shouldBeSkippedOnPosition(event.typing.range.endOffset - 1)
        is InlineCompletionEvent.DirectCall -> true
        else -> false
    }

    override suspend fun getSuggestionDebounced(request: InlineCompletionRequest): InlineCompletionSuggestion {
        val context = readAction { contextOf(request) } ?: return InlineCompletionSuggestion.Empty
        val completion = CompletionEngine.getInstance().complete(context) ?: return InlineCompletionSuggestion.Empty
        return InlineCompletionSingleSuggestion.build {
            emit(InlineCompletionGrayTextElement(completion))
            AICCStatistics.getInstance().onSuggestionShown()
        }
    }

    /** Returns null when the request is stale: the platform may still run it after the next keystroke. */
    private fun contextOf(request: InlineCompletionRequest): CompletionContext? {
        val text = request.document.immutableCharSequence
        val caretOffset = request.endOffset
        if (caretOffset > text.length || request.editor.caretModel.offset != caretOffset) return null
        return CompletionContext.around(text, caretOffset)
    }

    // An extension's companion object may only hold a logger and constants: it is initialized when the class loads.
    companion object {
        const val ID = "AICCInlineCompletionProvider"
        private const val DEBOUNCE_DELAY_MS = 150L
    }
}
