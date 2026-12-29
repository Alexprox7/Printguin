// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.net

import android.annotation.SuppressLint
import android.content.SharedPreferences
import androidx.core.content.edit
import java.net.Socket
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/**
 * Connessioni cifrate con le stampanti. Il loro certificato se lo fanno da sole, nessuna autorità lo conferma: si ricorda quello
 * visto la prima volta e si rifiuta chi, allo stesso indirizzo, ne presenta un altro. Aggiungere la stampante a mano azzera il ricordo.
 */
object Tls {
    @Volatile var pins: SharedPreferences? = null

    fun forget(host: String) { pins?.edit { remove(host) } }

    fun wrap(s: Socket, host: String, port: Int): Socket = try {
        val c = SSLContext.getInstance("TLS").apply { init(null, arrayOf(Pinned(host)), null) }
        (c.socketFactory.createSocket(s, host, port, true) as SSLSocket).apply { soTimeout = 10_000; startHandshake() }
    } catch (e: Exception) { s.close(); throw e }

    @SuppressLint("CustomX509TrustManager")
    private class Pinned(private val host: String) : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, type: String?) = throw CertificateException()
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, type: String?) {
            val mark = MessageDigest.getInstance("SHA-256").digest((chain?.firstOrNull() ?: throw CertificateException()).encoded).joinToString("") { "%02x".format(it) }
            val known = pins?.getString(host, null)
            if (known == null) pins?.edit { putString(host, mark) } else if (known != mark) throw CertificateException("certificato cambiato")
        }
        override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
    }
}
