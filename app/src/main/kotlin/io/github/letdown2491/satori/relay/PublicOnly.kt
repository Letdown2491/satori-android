package io.github.letdown2491.satori.relay

import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.net.UnknownHostException
import javax.net.SocketFactory

/**
 * Protection for requests to addresses that other people chose, such as images, link previews
 * and NIP-05 checks. Without it, a post could make Satori contact devices on the user's own
 * network, or send a request over plain HTTP.
 *
 * With Tor on, OkHttp hands the hostname to the proxy without looking it up, so no local DNS
 * lookup happens, and Tor can't reach the user's network.
 */
internal object PublicOnly {

    /**
     * Applies the protection. [direct] is true when there's no proxy: then every socket is also
     * checked when it connects, because OkHttp doesn't use [Dns] for IP addresses in a URL.
     */
    fun OkHttpClient.Builder.publicOnly(direct: Boolean): OkHttpClient.Builder = apply {
        dns(PublicOnlyDns)
        addInterceptor(HttpsOnly)
        // An HTTPS page can't redirect to plain HTTP.
        followSslRedirects(false)
        if (direct) socketFactory(PublicOnlySocketFactory)
    }

    /** Only allows addresses on the public internet. OkHttp calls this for every host, including redirects. */
    object PublicOnlyDns : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val addresses = Dns.SYSTEM.lookup(hostname).filter { isPublic(it) }
            if (addresses.isEmpty()) throw UnknownHostException("$hostname doesn't have a public address")
            return addresses
        }
    }

    /** Refuses plain HTTP. `.onion` addresses are already encrypted by Tor. */
    object HttpsOnly : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val url = chain.request().url
            if (!url.isHttps && !url.host.endsWith(".onion")) {
                throw IOException("Refused to load ${url.host} over plain HTTP")
            }
            return chain.proceed(chain.request())
        }
    }

    /** Refuses to connect a socket to a non-public address. */
    object PublicOnlySocketFactory : SocketFactory() {
        private class CheckedSocket : Socket() {
            override fun connect(endpoint: SocketAddress?, timeout: Int) {
                val address = (endpoint as? InetSocketAddress)?.address
                if (address == null || !isPublic(address)) {
                    throw IOException("Refused to connect to a non-public address")
                }
                super.connect(endpoint, timeout)
            }
        }

        override fun createSocket(): Socket = CheckedSocket()
        override fun createSocket(host: String, port: Int): Socket =
            CheckedSocket().apply { connect(InetSocketAddress(host, port)) }
        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
            throw UnsupportedOperationException()
        override fun createSocket(host: InetAddress, port: Int): Socket =
            CheckedSocket().apply { connect(InetSocketAddress(host, port)) }
        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
            throw UnsupportedOperationException()
    }

    fun isPublic(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
            address.isSiteLocalAddress || address.isMulticastAddress
        ) return false
        val b = address.address
        return when (address) {
            is Inet4Address -> {
                val first = b[0].toInt() and 0xff
                val second = b[1].toInt() and 0xff
                when {
                    first == 0 -> false // "this network"
                    first == 100 && second in 64..127 -> false // carrier-grade NAT
                    first == 192 && second == 0 && (b[2].toInt() and 0xff) == 0 -> false // IETF protocol assignments
                    first == 198 && second in 18..19 -> false // benchmarking
                    first >= 240 -> false // reserved and broadcast
                    else -> true
                }
            }
            is Inet6Address -> {
                val first = b[0].toInt() and 0xff
                when {
                    first and 0xfe == 0xfc -> false // unique local (fc00::/7)
                    isIpv4Mapped(b) -> isPublic(InetAddress.getByAddress(b.copyOfRange(12, 16)))
                    else -> true
                }
            }
            else -> false
        }
    }

    private fun isIpv4Mapped(b: ByteArray): Boolean =
        b.size == 16 && (0 until 10).all { b[it].toInt() == 0 } &&
            b[10].toInt() and 0xff == 0xff && b[11].toInt() and 0xff == 0xff
}
