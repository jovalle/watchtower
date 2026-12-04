package io.github.jovalle.watchtower.tv.remote

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.jovalle.watchtower.remote.Link
import java.io.ByteArrayInputStream
import java.io.IOException
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.util.Base64
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

internal fun normalizeRemoteCertificate(input: String): String {
    require(input.length <= 4096) { "Certificate is too large" }
    val encoded = Base64.getDecoder().decode(input.trim())
    val certificate = try {
        CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(encoded))
    } catch (error: CertificateException) {
        throw IllegalArgumentException("Invalid X.509 certificate", error)
    }
    require(certificate.encoded.contentEquals(encoded) && certificate.publicKey.algorithm == "EC") {
        "Expected one DER-encoded EC certificate"
    }
    return Base64.getEncoder().encodeToString(encoded)
}

internal object RemotePairing {
    val changes = MutableStateFlow(0)

    fun peer(context: Context): String? = preferences(context).getString("sony_certificate", null)

    fun store(context: Context, certificate: String?) {
        val update = preferences(context).edit().putString("sony_certificate", certificate)
        if (!update.commit()) throw IOException("Unable to save Sony pairing")
        changes.update { it + 1 }
    }

    private fun preferences(context: Context) = context.getSharedPreferences("remote_pairing", Context.MODE_PRIVATE)
}

class RemotePairingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!isOrderedBroadcast || !supportsShieldShortcuts(context)) return

        val prefix = "${context.packageName}.remote."
        val operation = intent.action?.takeIf { it.startsWith(prefix) }?.removePrefix(prefix) ?: return
        val peer = intent.getStringExtra("certificate")
        val result = goAsync()
        executor.execute {
            try {
                result.resultData = when (operation) {
                    "CERTIFICATE" -> Link.certificate(Link.identity())
                    "PAIR" -> {
                        RemotePairing.store(context, normalizeRemoteCertificate(requireNotNull(peer)))
                        "paired"
                    }
                    "CLEAR" -> {
                        RemotePairing.store(context, null)
                        "cleared"
                    }
                    else -> throw IllegalArgumentException("Unknown pairing operation")
                }
                result.resultCode = Activity.RESULT_OK
            } catch (error: Exception) {
                Log.w("WatchtowerRemote", "Remote pairing operation failed: ${error.javaClass.simpleName}")
                result.resultCode = Activity.RESULT_CANCELED
                result.resultData = "pairing failed"
            } finally {
                result.finish()
            }
        }
    }

    private companion object {
        val executor = Executors.newSingleThreadExecutor()
    }
}
