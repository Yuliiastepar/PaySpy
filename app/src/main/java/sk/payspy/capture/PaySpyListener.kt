package sk.payspy.capture

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import kotlinx.coroutines.launch
import sk.payspy.PaySpyApp

/** Bound by the system, also when the app is closed or after a reboot (S1.4, F1-03). Design 6.4. */
class PaySpyListener : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        handle(sbn)
    }

    /** Catches payments posted while the listener was not bound; the re-delivery check makes this idempotent. */
    override fun onListenerConnected() {
        try {
            activeNotifications?.forEach { handle(it) }
        } catch (e: Exception) {
            Log.e(TAG, "Reading active notifications failed", e)
        }
    }

    private fun handle(sbn: StatusBarNotification?) {
        try {
            if (sbn == null || sbn.packageName !in AllowedPackages.ALL) return
            val n = sbn.notification ?: return
            if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
            val extras = n.extras
            val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            val text = (extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: extras?.getCharSequence(Notification.EXTRA_TEXT))?.toString()
            val container = (applicationContext as PaySpyApp).container
            val pkg = sbn.packageName
            val postTime = sbn.postTime
            container.appScope.launch {
                try {
                    container.captureService.onNotification(pkg, title, text, postTime)
                } catch (e: Exception) {
                    Log.e(TAG, "Capture failed", e)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Notification handling failed", e)
        }
    }

    private companion object {
        const val TAG = "PaySpyListener"
    }
}
