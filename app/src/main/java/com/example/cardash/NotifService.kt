package com.example.cardash

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Reads this phone's notifications; also grants access to media sessions. */
class NotifService : NotificationListenerService() {

    override fun onListenerConnected() = refresh()
    override fun onNotificationPosted(sbn: StatusBarNotification) = refresh()
    override fun onNotificationRemoved(sbn: StatusBarNotification) = refresh()

    private fun refresh() {
        val pm = packageManager
        val active = try { activeNotifications } catch (e: Exception) { emptyArray() }
        DashState.notifications.value = active
            .filter { it.packageName != packageName && !it.isOngoing }
            .map {
                val ex = it.notification.extras
                val app = try {
                    pm.getApplicationLabel(pm.getApplicationInfo(it.packageName, 0)).toString()
                } catch (e: Exception) { it.packageName }
                NotifItem(
                    app,
                    ex.getCharSequence("android.title")?.toString() ?: "",
                    ex.getCharSequence("android.text")?.toString() ?: ""
                )
            }
            .filter { it.title.isNotBlank() || it.text.isNotBlank() }
            .reversed()
    }
}
