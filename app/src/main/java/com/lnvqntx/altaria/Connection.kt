package com.lnvqntx.altaria

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

const val SETTING_WIFI_ONLY = "wifiOnly"

fun settingsOf(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

private fun network(context: Context): NetworkCapabilities? =
    context.getSystemService(ConnectivityManager::class.java).run {
        getNetworkCapabilities(activeNetwork)
    }

fun isOnline(context: Context): Boolean =
    network(context)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true

/** False when the "Wi-Fi only" setting is on and the phone is using something else. */
fun mayStream(context: Context): Boolean {
    if (!settingsOf(context).getBoolean(SETTING_WIFI_ONLY, false)) return true
    val network = network(context) ?: return false
    return network.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
        network.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
}
