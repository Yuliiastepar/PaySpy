package sk.payspy.ui.settings

import android.content.Context
import android.os.PowerManager
import androidx.core.app.NotificationManagerCompat

/** Live system state (5.5, S5.1); never stored. Re-read by the screen on every ON_RESUME. */
object SystemStatus {
    fun notificationAccessGranted(ctx: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

    fun ignoringBatteryOptimizations(ctx: Context): Boolean =
        (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)
}
