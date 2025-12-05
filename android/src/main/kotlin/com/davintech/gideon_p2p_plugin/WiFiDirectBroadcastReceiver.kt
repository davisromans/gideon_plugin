package com.davintech.gideon_p2p_plugin

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.NetworkInfo
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.net.wifi.p2p.WifiP2pManager.ConnectionInfoListener
import android.net.wifi.p2p.WifiP2pManager.PeerListListener
import android.util.Log

class WiFiDirectBroadcastReceiver(
    private val manager: WifiP2pManager?,
    private val channel: WifiP2pManager.Channel?,
    private val onPeersAvailable: PeerListListener,
    private val onConnectionInfoAvailable: ConnectionInfoListener,
    private val onP2pStateChanged: (Boolean) -> Unit
) : BroadcastReceiver() {

    private val TAG = "WiFiDirectReceiver"

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                val state = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1)
                val isP2pEnabled = state == WifiP2pManager.WIFI_P2P_STATE_ENABLED
                onP2pStateChanged(isP2pEnabled)
                Log.d(TAG, "P2P State changed. Enabled: $isP2pEnabled")
            }
            WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                // Request the current list of discovered peers
                manager?.requestPeers(channel, onPeersAvailable)
                Log.d(TAG, "Peers list changed. Requesting new list.")
            }
            WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                val networkInfo: NetworkInfo? = intent.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO)
                if (networkInfo?.isConnected == true) {
                    // We are connected, request connection info (Group Owner IP)
                    manager?.requestConnectionInfo(channel, onConnectionInfoAvailable)
                    Log.d(TAG, "Connection established. Requesting info.")
                } else {
                    // Disconnected
                    onConnectionInfoAvailable.onConnectionInfoAvailable(WifiP2pInfo().apply { groupFormed = false })
                    Log.d(TAG, "Disconnected.")
                }
            }
            WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION -> {
                // This device info has changed
                // val device: WifiP2pDevice? = intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_DEVICE)
                // Log.d(TAG, "Device info changed: ${device?.deviceName}")
            }
        }
    }
}