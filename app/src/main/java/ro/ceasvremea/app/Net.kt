package ro.ceasvremea.app

import android.content.Context
import android.os.Build
import org.conscrypt.Conscrypt
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Socket
import java.net.URL
import java.security.KeyStore
import java.security.Security
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * HTTP helper that works on Android 4.4:
 *  - Conscrypt gives modern TLS (old Android only enables TLS 1.0 by default),
 *  - an up-to-date list of root certificates is bundled (old Android doesn't trust
 *    Let's Encrypt and other newer authorities),
 *  - if HTTPS still fails, the same address is tried over plain HTTP.
 */
object Net {
    private const val USER_AGENT = "CeasVremea/1.0 (Android)"

    fun init(context: Context) {
        try {
            if (Build.VERSION.SDK_INT < 29) {
                Security.insertProviderAt(Conscrypt.newProvider(), 1)
            }
        } catch (t: Throwable) {
            // Conscrypt not available on this CPU: continue with the system TLS
        }
        try {
            val trust = buildTrustManager(context)
            val ctx = SSLContext.getInstance("TLS")
            ctx.init(null, arrayOf(trust), null)
            HttpsURLConnection.setDefaultSSLSocketFactory(ModernTlsSocketFactory(ctx.socketFactory))
        } catch (t: Throwable) {
            // keep system defaults
        }
    }

    /** System roots + bundled roots (Mozilla list). */
    private fun buildTrustManager(context: Context): X509TrustManager {
        val ks = KeyStore.getInstance(KeyStore.getDefaultType())
        ks.load(null, null)
        // bundled roots
        val cf = CertificateFactory.getInstance("X.509")
        context.resources.openRawResource(R.raw.cacert).use { input ->
            var i = 0
            for (cert in cf.generateCertificates(input)) {
                ks.setCertificateEntry("bundled-${i++}", cert)
            }
        }
        // system roots
        runCatching {
            val system = KeyStore.getInstance("AndroidCAStore")
            system.load(null, null)
            for (alias in system.aliases()) {
                val c = system.getCertificate(alias) as? X509Certificate ?: continue
                ks.setCertificateEntry("system-$alias", c)
            }
        }
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        tmf.init(ks)
        return tmf.trustManagers.first { it is X509TrustManager } as X509TrustManager
    }

    /** GET a URL as text. https -> falls back to http on TLS/connection problems. */
    fun get(url: String, timeoutMs: Int = 15_000): String {
        try {
            return fetch(url, timeoutMs)
        } catch (e: IOException) {
            if (url.startsWith("https://")) {
                return fetch("http://" + url.removePrefix("https://"), timeoutMs)
            }
            throw e
        }
    }

    private fun fetch(url: String, timeoutMs: Int): String {
        var current = url
        repeat(4) {
            val conn = URL(current).openConnection() as HttpURLConnection
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Accept", "application/json, */*")
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location") ?: throw IOException("Redirect fără adresă")
                    current = URL(URL(current), location).toString()
                    return@repeat
                }
                if (code != 200) throw IOException("HTTP $code")
                return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                conn.disconnect()
            }
        }
        throw IOException("Prea multe redirecționări")
    }

    /** Turns on TLS 1.2 (and 1.3 when available) on every socket. */
    private class ModernTlsSocketFactory(private val base: SSLSocketFactory) : SSLSocketFactory() {
        override fun getDefaultCipherSuites(): Array<String> = base.defaultCipherSuites
        override fun getSupportedCipherSuites(): Array<String> = base.supportedCipherSuites

        private fun patch(s: Socket): Socket {
            if (s is SSLSocket) {
                val wanted = listOf("TLSv1.3", "TLSv1.2", "TLSv1.1", "TLSv1")
                val enabled = s.supportedProtocols.filter { it in wanted }
                if (enabled.isNotEmpty()) s.enabledProtocols = enabled.toTypedArray()
            }
            return s
        }

        override fun createSocket(s: Socket?, host: String?, port: Int, autoClose: Boolean): Socket =
            patch(base.createSocket(s, host, port, autoClose))
        override fun createSocket(host: String?, port: Int): Socket = patch(base.createSocket(host, port))
        override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket =
            patch(base.createSocket(host, port, localHost, localPort))
        override fun createSocket(host: InetAddress?, port: Int): Socket = patch(base.createSocket(host, port))
        override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket =
            patch(base.createSocket(address, port, localAddress, localPort))
    }
}
