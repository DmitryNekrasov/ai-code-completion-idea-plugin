package com.aicc.aicodecompletionideaplugin.status

import com.intellij.notification.Notification
import com.intellij.notification.Notifications
import com.intellij.openapi.application.ApplicationManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase

class AICCServerStatusTest : BasePlatformTestCase() {
    private val notifications = mutableListOf<Notification>()
    private var statusChanges = 0

    override fun setUp() {
        super.setUp()
        ApplicationManager.getApplication().messageBus.connect(testRootDisposable).apply {
            subscribe(Notifications.TOPIC, object : Notifications {
                override fun notify(notification: Notification) {
                    notifications += notification
                }
            })
            subscribe(AICCStatusListener.TOPIC, AICCStatusListener { statusChanges++ })
        }
    }

    fun testAnnouncesAFailureOnce() {
        val status = AICCServerStatus()

        status.update(ServerStatus.Unreachable("http://localhost:11434"))
        status.update(ServerStatus.Unreachable("http://localhost:11434"))

        assertEquals(1, notifications.size)
        assertTrue(notifications.single().content.contains("http://localhost:11434"))
        assertEquals(1, statusChanges)
    }

    fun testAnnouncesTheFailureAgainAfterARecovery() {
        val status = AICCServerStatus()

        status.update(ServerStatus.Unreachable("http://localhost:11434"))
        status.update(ServerStatus.Ok)
        status.update(ServerStatus.Unreachable("http://localhost:11434"))

        assertEquals(2, notifications.size)
        assertEquals(3, statusChanges)
    }

    fun testShowsAnotherMessageOfTheSameFailureOnlyInTheStatusBar() {
        val status = AICCServerStatus()

        status.update(ServerStatus.Error("model requires more system memory (5.6 GiB) than is available (3.1 GiB)"))
        status.update(ServerStatus.Error("model requires more system memory (5.6 GiB) than is available (2.9 GiB)"))

        assertEquals(1, notifications.size)
        assertEquals(2, statusChanges)
        assertTrue(status.status.description.contains("(2.9 GiB)"))
    }

    fun testTimeoutBetweenFailuresDoesNotRepeatTheAnnouncement() {
        val status = AICCServerStatus()

        status.update(ServerStatus.Error("out of memory"))
        status.update(ServerStatus.Timeout)
        status.update(ServerStatus.Error("out of memory"))

        assertEquals(1, notifications.size)
    }

    fun testAnnouncesAnotherKindOfFailure() {
        val status = AICCServerStatus()

        status.update(ServerStatus.Unreachable("http://localhost:11434"))
        status.update(ServerStatus.ModelNotFound("codellama:7b-code"))

        assertEquals(2, notifications.size)
    }

    fun testAnnouncesEachKindOfFailureOnceUntilARecovery() {
        val status = AICCServerStatus()

        status.update(ServerStatus.Unreachable("http://gpu-box:11434"))
        status.update(ServerStatus.ConnectionFailed("Connection reset"))
        status.update(ServerStatus.Unreachable("http://gpu-box:11434"))
        status.update(ServerStatus.ConnectionFailed("EOF reached while reading"))

        assertEquals(2, notifications.size)
        assertEquals(4, statusChanges)
    }

    fun testAnnouncesTheFailureAgainAfterTheSettingsChange() {
        val status = AICCServerStatus()

        status.update(ServerStatus.Unreachable("http://localhost:11434"))
        status.update(ServerStatus.Unknown)
        status.update(ServerStatus.Unreachable("http://gpu-box:11434"))

        assertEquals(2, notifications.size)
    }

    fun testOnlyShowsTimeoutsInTheStatusBar() {
        AICCServerStatus().update(ServerStatus.Timeout)

        assertEmpty(notifications)
        assertEquals(1, statusChanges)
    }

    fun testDescriptionsTellWhatToDo() {
        assertTrue(ServerStatus.ModelNotFound("codellama:7b-code").description.contains("ollama pull codellama:7b-code"))
        assertTrue(ServerStatus.InvalidUrl("http://local host").description.contains("Fix it in the settings"))
        assertTrue(ServerStatus.HttpError(502).description.contains("HTTP 502. Make sure that the server URL points"))
    }

    fun testDescriptionsEscapeServerMessages() {
        assertTrue(ServerStatus.Error("unexpected <EOF>").description.contains("unexpected &lt;EOF&gt;"))
    }
}
