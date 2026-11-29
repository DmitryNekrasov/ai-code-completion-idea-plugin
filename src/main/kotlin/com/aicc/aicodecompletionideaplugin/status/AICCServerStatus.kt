package com.aicc.aicodecompletionideaplugin.status

import com.aicc.aicodecompletionideaplugin.AICCBundle
import com.aicc.aicodecompletionideaplugin.settings.AICCConfigurable
import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.options.ShowSettingsUtil
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import kotlin.reflect.KClass

@Service(Service.Level.APP)
class AICCServerStatus internal constructor(
    private val onChange: () -> Unit,
    private val announce: (ServerStatus.Failure) -> Unit,
) {
    constructor() : this(onChange = { AICCStatusListener.publish() }, announce = ::notifyAbout)

    private val current = AtomicReference<ServerStatus>(ServerStatus.Unknown)

    /** The kinds of failure announced since the server last worked or the settings last changed. */
    private val announced: MutableSet<KClass<out ServerStatus.Failure>> = ConcurrentHashMap.newKeySet()

    val status: ServerStatus
        get() = current.get()

    /**
     * Reports every change to [onChange], but [announce]s only a kind of failure that hasn't been announced since the
     * server last worked, because the message of an error can differ from one request to the next, and a flaky
     * connection can switch back and forth between two kinds.
     */
    fun update(status: ServerStatus) {
        if (current.getAndSet(status) == status) return
        onChange()
        when (status) {
            ServerStatus.Unknown, ServerStatus.Ok -> announced.clear()
            // A timeout is often temporary, for example while a model loads, so the status bar is enough for it.
            ServerStatus.Timeout -> {}
            is ServerStatus.Failure -> if (announced.add(status::class)) announce(status)
        }
    }

    companion object {
        const val NOTIFICATION_GROUP = "AI Code Completion"

        fun getInstance(): AICCServerStatus = service()
    }
}

private fun notifyAbout(failure: ServerStatus.Failure) {
    NotificationGroupManager.getInstance().getNotificationGroup(AICCServerStatus.NOTIFICATION_GROUP)
        .createNotification(AICCBundle.message("notification.title"), failure.description, NotificationType.WARNING)
        .addAction(NotificationAction.createSimpleExpiring(AICCBundle.message("notification.openSettings")) {
            ShowSettingsUtil.getInstance().showSettingsDialog(null, AICCConfigurable::class.java)
        })
        .notify(null)
}
