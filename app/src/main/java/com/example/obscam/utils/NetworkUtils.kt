package com.example.obscam.utils

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.NetworkInterface

object NetworkUtils {

    fun getWifiIpAddress(context: Context): String? {
        try {
            val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val activeNetwork = connectivityManager?.activeNetwork ?: return null
            val capabilities = connectivityManager.getNetworkCapabilities(activeNetwork) ?: return null

            if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
                for (networkInterface in interfaces) {
                    val addresses = networkInterface.inetAddresses
                    for (address in addresses) {
                        if (!address.isLoopbackAddress && address is Inet4Address) {
                            return address.hostAddress
                        }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return null
    }

    fun getWifiStreamUrl(context: Context, port: Int = 8080): String {
        val ip = getWifiIpAddress(context) ?: "192.168.X.X"
        return "http://$ip:$port/video"
    }

    fun getUsbStreamUrl(port: Int = 8080): String {
        return "http://127.0.0.1:$port/video"
    }

    fun getAdbForwardCommand(port: Int = 8080): String {
        return "adb forward tcp:$port tcp:$port"
    }

    fun getAdbFullPathCommand(port: Int = 8080): String {
        return "\"%LOCALAPPDATA%\\Android\\Sdk\\platform-tools\\adb.exe\" forward tcp:$port tcp:$port"
    }
}
