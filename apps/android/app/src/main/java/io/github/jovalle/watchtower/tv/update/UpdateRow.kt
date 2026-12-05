package io.github.jovalle.watchtower.tv.update

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.jovalle.watchtower.tv.luma.components.LumaSheetRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun UpdateRow() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var release by remember { mutableStateOf<TvRelease?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    LumaSheetRow(
        label = when {
            busy && release == null -> "Checking for Updates"
            busy -> "Downloading Update"
            release != null -> "Install Update ${release?.tag}"
            else -> "Check for Updates"
        },
        subtitle = message,
        onClick = click@{
            if (busy) return@click
            busy = true
            scope.launch {
                val update = release
                try {
                    message = null
                    when {
                        update == null -> {
                            release = TvUpdater.check()
                            if (release == null) message = "Watchtower is up to date."
                        }
                        !context.packageManager.canRequestPackageInstalls() -> {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:${context.packageName}"),
                                ),
                            )
                            message = "Allow installs from Watchtower, then select the update again."
                        }
                        else -> TvUpdater.install(context, TvUpdater.download(context, update))
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.w("WatchtowerUpdate", "Update action failed", error)
                    message = if (update == null) {
                        "Couldn’t check for an update. Try again later."
                    } else {
                        "Couldn’t prepare the update. Try again."
                    }
                } finally {
                    busy = false
                }
            }
        },
    )
}
