package dev.dickey.herdroid.ui

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/** Android 17 (API 37) blocks connections to LAN hosts, the emulator's 10.0.2.2 included, until this runtime permission is granted. */
object LocalNetwork {
    const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

    fun needsAsking(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 37 && context.checkSelfPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED
}

/** Returns a function that runs its argument once local network access is settled (granted, denied, or not needed on this Android). */
@Composable
fun rememberLocalNetworkAsker(context: Context): (() -> Unit) -> Unit {
    val pending = remember { arrayOfNulls<() -> Unit>(1) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        pending[0]?.let { next -> pending[0] = null; next() }
    }
    return { next ->
        if (LocalNetwork.needsAsking(context)) { pending[0] = next; launcher.launch(LocalNetwork.PERMISSION) } else next()
    }
}

/** Android 13+ asks before an app may post notifications. */
object NotificationAccess {
    const val PERMISSION = "android.permission.POST_NOTIFICATIONS"

    fun needsAsking(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED
}

/** Returns a function that asks for the notification permission when it is missing. [onSettled] hears whether the app may notify, asked or not. */
@Composable
fun rememberNotificationAsker(context: Context, onSettled: (Boolean) -> Unit = {}): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onSettled(it) }
    return { if (NotificationAccess.needsAsking(context)) launcher.launch(NotificationAccess.PERMISSION) else onSettled(true) }
}
