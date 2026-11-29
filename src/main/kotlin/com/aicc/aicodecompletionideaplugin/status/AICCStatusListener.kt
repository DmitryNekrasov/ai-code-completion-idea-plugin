package com.aicc.aicodecompletionideaplugin.status

import com.intellij.openapi.application.ApplicationManager
import com.intellij.util.messages.Topic

/** Notified when something the status bar shows changes: the server status or the cache counters. */
fun interface AICCStatusListener {
    fun statusChanged()

    companion object {
        @JvmField
        @Topic.AppLevel
        val TOPIC = Topic(AICCStatusListener::class.java, Topic.BroadcastDirection.NONE)

        fun publish() {
            ApplicationManager.getApplication().messageBus.syncPublisher(TOPIC).statusChanged()
        }
    }
}
