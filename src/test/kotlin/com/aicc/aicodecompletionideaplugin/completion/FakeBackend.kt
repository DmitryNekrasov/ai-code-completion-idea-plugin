package com.aicc.aicodecompletionideaplugin.completion

import java.util.concurrent.CopyOnWriteArrayList

/** Answers every request with [reply] and remembers the contexts it was asked about. */
class FakeBackend : CompletionBackend {
    val contexts = CopyOnWriteArrayList<CompletionContext>()

    @Volatile
    var reply: () -> Generation = { Generation("", "stop") }

    fun replyWith(text: String) {
        reply = { Generation(text, "stop") }
    }

    override suspend fun generate(
        endpoint: ModelEndpoint,
        context: CompletionContext,
        isEnough: (CharSequence) -> Boolean,
    ): Generation {
        contexts += context
        return reply()
    }
}
