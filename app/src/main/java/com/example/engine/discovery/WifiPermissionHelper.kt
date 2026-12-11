package com.example.engine.discovery

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import java.net.Inet4Address
import java.net.NetworkInterface

data class WifiNetworkInfo(
    val isWifiConnected: Boolean,
    val wifiNetwork: Network? = null,
    val localIpv4: String? = null,
    val gatewayIpv4: String? = null,
    val subnetPrefix: String? = null,
    val interfaceName: String? = null
)

/**
 * Handles Android 7–16 Wi-Fi & Local Network discovery permissions and active Wi-Fi Network lookup.
 * - Android 13–16 (API 33–36): Uses NEARBY_WIFI_DEVICES (neverForLocation) for Nearby Devices & Android 16 Local Network access.
 * - Android 12 and lower (API <= 32): Uses ACCESS_FINE_LOCATION for local Wi-Fi discovery.
 * Never silently ignores missing permissions.
 */
object WifiPermissionHelper {

    fun requiredDiscoveryPermissions(sdkInt: Int = Build.VERSION.SDK_INT): Array<String> {
        return if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    fun hasDiscoveryPermissions(context: Context): Boolean {
        return requiredDiscoveryPermissions().all { perm ->
            ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun permissionRationaleText(sdkInt: Int = Build.VERSION.SDK_INT): String {
        return if (sdkInt >= 36) {
            "Android 16 requires the 'Nearby devices' (Local Network) permission to discover and connect to Wi-Fi printers on your router or Wi-Fi Direct."
        } else if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            "Android requires the 'Nearby Wi-Fi devices' permission to search for printers on your Wi-Fi network without collecting your location."
        } else {
            "Android 12 and earlier require Location permission to discover Wi-Fi printers on the local network."
        }
    }

    fun createAppSettingsIntent(context: Context): Intent {
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /**
     * Finds the active Wi-Fi Network (even when Wi-Fi Direct has no internet and mobile data is active!)
     * and extracts its local IPv4 address, /24 subnet prefix, and router/printer gateway IP.
     */
    fun inspectActiveWifiNetwork(context: Context): WifiNetworkInfo {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return WifiNetworkInfo(isWifiConnected = false)

        @Suppress("DEPRECATION")
        val allNetworks = runCatching { cm.allNetworks }.getOrDefault(emptyArray())
        val wifiNet = allNetworks.firstOrNull { net ->
            val caps = runCatching { cm.getNetworkCapabilities(net) }.getOrNull()
            caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        } ?: cm.activeNetwork?.takeIf { net ->
            val caps = runCatching { cm.getNetworkCapabilities(net) }.getOrNull()
            caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        }

        if (wifiNet != null) {
            val linkProps = runCatching { cm.getLinkProperties(wifiNet) }.getOrNull()
            val ipv4 = linkProps?.linkAddresses
                ?.map { it.address }
                ?.filterIsInstance<Inet4Address>()
                ?.firstOrNull { !it.isLoopbackAddress }
                ?.hostAddress

            val gateway = linkProps?.routes
                ?.mapNotNull { it.gateway }
                ?.filterIsInstance<Inet4Address>()
                ?.firstOrNull { !it.isLoopbackAddress && it.hostAddress != "0.0.0.0" }
                ?.hostAddress

            val prefix = ipv4?.let { addr ->
                val parts = addr.split(".")
                if (parts.size == 4) "${parts[0]}.${parts[1]}.${parts[2]}" else null
            }

            return WifiNetworkInfo(
                isWifiConnected = true,
                wifiNetwork = wifiNet,
                localIpv4 = ipv4,
                gatewayIpv4 = gateway,
                subnetPrefix = prefix,
                interfaceName = linkProps?.interfaceName
            )
        }

        // Fallback: inspect wlan* NetworkInterface directly (helpful on Wi-Fi Direct / P2P)
        val fallbackIp = findWlanInterfaceIpv4()
        if (fallbackIp != null) {
            val (ifaceName, ip) = fallbackIp
            val parts = ip.split(".")
            val prefix = if (parts.size == 4) "${parts[0]}.${parts[1]}.${parts[2]}" else null
            return WifiNetworkInfo(
                isWifiConnected = true,
                wifiNetwork = null,
                localIpv4 = ip,
                gatewayIpv4 = prefix?.let { "$it.1" },
                subnetPrefix = prefix,
                interfaceName = ifaceName
            )
        }

        return WifiNetworkInfo(isWifiConnected = false)
    }

    fun findWlanNetworkInterface(preferredName: String? = null): NetworkInterface? {
        return runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback && it.supportsMulticast() }
            if (!preferredName.isNullOrBlank()) {
                ifaces.firstOrNull { it.name == preferredName }?.let { return@runCatching it }
            }
            ifaces.firstOrNull {
                it.name.startsWith("wlan", ignoreCase = true) ||
                    it.name.startsWith("p2p", ignoreCase = true) ||
                    it.name.startsWith("wifi", ignoreCase = true)
            } ?: ifaces.firstOrNull { iface ->
                iface.inetAddresses.toList().any { it is Inet4Address && !it.isLoopbackAddress }
            }
        }.getOrNull()
    }

    private fun findWlanInterfaceIpv4(): Pair<String, String>? {
        return runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback }
            for (iface in ifaces) {
                if (iface.name.startsWith("wlan", ignoreCase = true) ||
                    iface.name.startsWith("p2p", ignoreCase = true)
                ) {
                    val addr = iface.inetAddresses.toList()
                        .filterIsInstance<Inet4Address>()
                        .firstOrNull { !it.isLoopbackAddress }
                    if (addr?.hostAddress != null) {
                        return@runCatching iface.name to addr.hostAddress!!
                    }
                }
            }
            null
        }.getOrNull()
    }
}
