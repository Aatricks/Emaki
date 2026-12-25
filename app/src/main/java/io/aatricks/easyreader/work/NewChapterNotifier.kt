package io.aatricks.easyreader.work

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.aatricks.easyreader.MainActivity
import io.aatricks.easyreader.R

private const val CHANNEL_ID = "new_chapters"
private const val NOTIFICATION_ID = 0x0C4A

private fun canNotify(context: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
    PackageManager.PERMISSION_GRANTED

/** Says which series the background check found new chapters for. */
internal fun notifyNewChapters(context: Context, titles: List<String>) {
    if (titles.isEmpty() || !canNotify(context)) return
    val manager = NotificationManagerCompat.from(context)
    manager.createNotificationChannel(
        NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_DEFAULT)
            .setName(context.getString(R.string.new_chapters_channel))
            .build()
    )
    val openApp = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE
    )
    val names = titles.joinToString(", ")
    val notification = NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_launcher_monochrome)
        .setContentTitle(context.resources.getQuantityString(R.plurals.new_chapters_title, titles.size, titles.size))
        .setContentText(names)
        .setStyle(NotificationCompat.BigTextStyle().bigText(names))
        .setContentIntent(openApp)
        .setAutoCancel(true)
        .build()
    // The user can take the permission back between the check above and this call.
    runCatching { manager.notify(NOTIFICATION_ID, notification) }
}

/** Android stops showing the question by itself once the user has refused it twice. */
@Composable
internal fun NotificationPermissionRequest() {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (!canNotify(context)) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
