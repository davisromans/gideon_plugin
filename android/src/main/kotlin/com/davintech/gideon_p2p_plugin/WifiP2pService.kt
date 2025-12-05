package com.davintech.gideon_p2p_plugin

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper
import android.util.Log
import androidx.annotation.RequiresPermission
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.net.InetAddress

class WifiP2pService(
    private val context: Context,
    private val coroutineScope: CoroutineScope,
    private val onGroupInfoAvailable: (InetAddress) -> Unit
) {
    companion object {
        private const val TAG = "WifiP2pService"
    }

    private var manager: WifiP2pManager? = null
    private var channel: WifiP2pManager.Channel? = null
    private var receiver: BroadcastReceiver? = null

    private val intentFilter = IntentFilter().apply {
        addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
    }

    private val _peers = MutableStateFlow<List<Peer>>(emptyList())
    val peers: StateFlow<List<Peer>> = _peers

    private val _connectionInfo = MutableStateFlow<WifiP2pInfo?>(null)
    val connectionInfo: StateFlow<WifiP2pInfo?> = _connectionInfo

    private val _p2pState = MutableStateFlow(false)
    val p2pState: StateFlow<Boolean> = _p2pState

    @SuppressLint("MissingPermission")
    fun initialize() {
        manager = context.getSystemService(Context.WIFI_P2P_SERVICE) as WifiP2pManager
        channel = manager?.initialize(context, Looper.getMainLooper(), null)

        receiver = WiFiDirectBroadcastReceiver(
            manager = manager,
            channel = channel,
            onPeersAvailable = { updatePeers(it.deviceList.toList()) },
            onConnectionInfoAvailable = ::handleConnectionInfo,
            onP2pStateChanged = { _p2pState.value = it }
        )
        context.registerReceiver(receiver, intentFilter)
    }

    private fun checkPermissions(): Boolean {
        val fineLocation = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val wifiState = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_WIFI_STATE) == PackageManager.PERMISSION_GRANTED
        val changeWifiState = ContextCompat.checkSelfPermission(context, Manifest.permission.CHANGE_WIFI_STATE) == PackageManager.PERMISSION_GRANTED

        val nearbyWifiDevices = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED
        } else true

        if (!fineLocation || !wifiState || !changeWifiState || !nearbyWifiDevices) {
            Log.e(TAG, "Missing necessary permissions for Wi-Fi P2P")
            return false
        }
        return true
    }

    @RequiresPermission(allOf = [Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.NEARBY_WIFI_DEVICES])
    fun startDiscovery() {
        if (!checkPermissions() || manager == null || channel == null) return

        manager?.discoverPeers(channel, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                Log.d(TAG, "Peer discovery initiated successfully")
            }

            override fun onFailure(reasonCode: Int) {
                Log.e(TAG, "Peer discovery failed. Code: $reasonCode")
            }
        })
    }

    @RequiresPermission(allOf = [Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.NEARBY_WIFI_DEVICES])
    fun connect(peerAddress: String) {
        if (!checkPermissions() || manager == null || channel == null) return

        val config = WifiP2pConfig().apply {
            deviceAddress = peerAddress
        }

        manager?.connect(channel, config, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                Log.d(TAG, "Connection initiation successful to $peerAddress")
            }

            override fun onFailure(reasonCode: Int) {
                Log.e(TAG, "Connection initiation failed. Code: $reasonCode")
            }
        })
    }

    fun cancelConnect() {
        manager?.cancelConnect(channel, null)
    }

    @RequiresPermission(allOf = [Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.NEARBY_WIFI_DEVICES])
    private fun requestPeers() {
        if (!checkPermissions() || manager == null || channel == null) return

        manager?.requestPeers(channel) { peersList ->
            updatePeers(peersList.deviceList.toList())
        }
    }

    private fun updatePeers(devices: List<WifiP2pDevice>) {
        _peers.value = devices.map { Peer.fromWifiP2pDevice(it) }
    }

    private fun handleConnectionInfo(info: WifiP2pInfo) {
        _connectionInfo.value = info
        if (info.groupFormed && info.isGroupOwner) {
            // Group Owner (Server) - Has the server IP
            coroutineScope.launch {
                info.groupOwnerAddress?.let(onGroupInfoAvailable)
            }
        } else if (info.groupFormed) {
            // Client - Has the Group Owner's IP to connect to
            coroutineScope.launch {
                info.groupOwnerAddress?.let(onGroupInfoAvailable)
            }
        }
    }

    @RequiresPermission(allOf = [Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.NEARBY_WIFI_DEVICES])
    fun disconnect() {
        manager?.removeGroup(channel, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                Log.d(TAG, "Group removed successfully")
                _connectionInfo.value = null
            }
            override fun onFailure(reason: Int) {
                Log.e(TAG, "Failed to remove group: $reason")
            }
        })
        manager?.cancelConnect(channel, null)
    }

    fun cleanup() {
        try {
            if (receiver != null) {
                context.unregisterReceiver(receiver)
            }
            disconnect()
        } catch (e: Exception) {
            Log.e(TAG, "Error cleaning up WifiP2pService: ${e.message}")
        }
    }
}