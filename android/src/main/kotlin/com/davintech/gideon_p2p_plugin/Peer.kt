package com.davintech.gideon_p2p_plugin

import android.net.wifi.p2p.WifiP2pDevice

data class Peer(
    val name: String,
    val address: String,
    var status: String,
    val isGroupOwner: Boolean
) {
    fun toMap(): Map<String, Any?> = mapOf(
        "name" to name,
        "address" to address,
        "status" to status,
        "isGroupOwner" to isGroupOwner
    )

    companion object {
        fun fromWifiP2pDevice(device: WifiP2pDevice): Peer {
            return Peer(
                name = device.deviceName,
                address = device.deviceAddress,
                status = getStatusString(device.status),
                isGroupOwner = device.isGroupOwner
            )
        }

        private fun getStatusString(status: Int): String {
            return when (status) {
                WifiP2pDevice.AVAILABLE -> "Available"
                WifiP2pDevice.INVITED -> "Invited"
                WifiP2pDevice.CONNECTED -> "Connected"
                WifiP2pDevice.FAILED -> "Failed"
                WifiP2pDevice.UNAVAILABLE -> "Unavailable"
                else -> "Unknown"
            }
        }
    }
}