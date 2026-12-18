package io.github.sekari.data.update

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.io.IOException

internal class WifiDownloadClient(
    val http: OkHttpClient,
    val isCurrent: () -> Boolean,
)

internal fun Context.wifiDownloadClients(client: OkHttpClient): Flow<WifiDownloadClient?> {
    val manager = getSystemService(ConnectivityManager::class.java)
        ?: return flow { throw IOException("No connectivity service") }
    return manager.defaultWifi().distinctUntilChanged().map { network ->
        // 기본 네트워크가 바뀌고 콜백이 도착하기 전에도 셀룰러 연결을 사용하지 않습니다.
        network?.let {
            val http = client
                .newBuilder()
                .connectionPool(ConnectionPool())
                .socketFactory(network.socketFactory)
                .dns { hostname -> network.getAllByName(hostname).toList() }
                .build()
            WifiDownloadClient(http) {
                manager.activeNetwork == network && manager.getNetworkCapabilities(network)?.isDownloadWifi() == true
            }
        }
    }
}

private fun NetworkCapabilities.isDownloadWifi() =
    hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
        !hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
        hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

private fun ConnectivityManager.defaultWifi(): Flow<Network?> =
    callbackFlow {
        trySend(null)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(null)
            }

            override fun onCapabilitiesChanged(
                network: Network,
                capabilities: NetworkCapabilities,
            ) {
                trySend(network.takeIf { capabilities.isDownloadWifi() })
            }

            override fun onLost(network: Network) {
                trySend(null)
            }
        }
        try {
            registerDefaultNetworkCallback(callback)
        } catch (error: SecurityException) {
            throw IOException("Cannot monitor Wi-Fi", error)
        }
        awaitClose { unregisterNetworkCallback(callback) }
    }
