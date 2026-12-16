package io.github.letdown2491.satori.relay

/**
 * Android 17 asks before an app reaches other devices on the local network (ACCESS_LOCAL_NETWORK,
 * #73). The local relay can be on this phone, which needs no permission, or on another device,
 * which does.
 */
object LocalNetwork {
    const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

    /** The Android version that asks: 17 (API 37). */
    const val ASKS_FROM_SDK = 37

    /** Whether reaching this relay needs the permission: anything but this phone itself. */
    fun needsPermission(url: String): Boolean {
        val host = url.substringAfter("://").substringBefore('/').let { authority ->
            if (authority.startsWith("[")) authority.substringBefore(']').removePrefix("[")
            else authority.substringBefore(':')
        }.lowercase()
        if (host.isEmpty()) return false
        val loopback = host == "localhost" || host.endsWith(".localhost") ||
            host.startsWith("127.") || host == "::1"
        return !loopback
    }
}
