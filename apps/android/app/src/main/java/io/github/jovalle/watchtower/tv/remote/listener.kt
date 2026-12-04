package io.github.jovalle.watchtower.tv.remote

import android.util.Log
import io.github.jovalle.watchtower.remote.Link
import java.io.IOException
import javax.net.ssl.SSLServerSocket

internal class RemoteListener(
    private val certificate: String,
    private val openTarget: (Int) -> Boolean,
) : AutoCloseable {
    @Volatile private var closed = false
    private var listener: SSLServerSocket? = null
    private var connection: Link? = null
    private val worker = Thread(::run, "Watchtower Remote Listener").also { it.start() }

    private fun run() {
        while (!closed) {
            try {
                listen()
            } catch (error: Exception) {
                if (!closed) Log.w("WatchtowerRemote", "Unable to listen for the Sony remote: ${error.javaClass.simpleName}")
            }
            if (!closed) {
                try {
                    Thread.sleep(2000)
                } catch (_: InterruptedException) {
                    return
                }
            }
        }
    }

    private fun listen() {
        val context = Link.context(Link.identity(), certificate)
        Link.listen(context).use { server ->
            synchronized(this) {
                if (closed) return
                listener = server
            }
            while (!closed) {
                try {
                    Link.accept(server).use { client ->
                        synchronized(this) {
                            if (closed) return
                            connection = client
                        }
                        try {
                            client.serve { action -> !closed && openTarget(action) }
                        } finally {
                            synchronized(this) { connection = null }
                        }
                    }
                } catch (error: IOException) {
                    if (server.isClosed) return
                    // A failed handshake or an idle peer must not close the paired listener.
                }
            }
        }
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        runCatching { listener?.close() }
        runCatching { connection?.close() }
        worker.interrupt()
    }
}
