package com.davintech.gideon_p2p_plugin

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import androidx.annotation.NonNull
import androidx.core.content.ContextCompat
import io.flutter.embedding.engine.plugins.FlutterPlugin
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import io.flutter.plugin.common.MethodChannel.MethodCallHandler
import io.flutter.plugin.common.MethodChannel.Result
import io.flutter.plugin.common.EventChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicBoolean

class GideonP2pPlugin: FlutterPlugin, MethodCallHandler {
    private lateinit var methodChannel: MethodChannel
    private lateinit var applicationContext: Context
    private lateinit var pluginScope: CoroutineScope

    // Plugin Components
    private lateinit var wifiP2pService: WifiP2pService
    private lateinit var connectionManager: ConnectionManager
    private lateinit var audioStreamManager: AudioStreamManager

    // Internal state flow for muting the local mic
    private val isMutedFlow = MutableStateFlow(false)

    // Combined connection state for Dart
    private val dartConnectionState = MutableStateFlow(ConnectionStatus.DISCONNECTED.name)

    // Lifecycle check for Audio Streaming
    private val isAudioStreaming = AtomicBoolean(false)

    override fun onAttachedToEngine(@NonNull flutterPluginBinding: FlutterPlugin.FlutterPluginBinding) {
        applicationContext = flutterPluginBinding.applicationContext
        pluginScope = CoroutineScope(Dispatchers.Default + SupervisorJob())

        methodChannel = MethodChannel(flutterPluginBinding.binaryMessenger, "com.davintech.gideon/p2p_methods")
        methodChannel.setMethodCallHandler(this)

        // Initialize core services
        connectionManager = ConnectionManager(pluginScope)
        audioStreamManager = AudioStreamManager(
            context = applicationContext,
            coroutineScope = pluginScope,
            onStreamError = ::onAudioStreamError
        )

        // Initialize P2P Service. Pass in a callback for when the P2P connection gives us the IP address.
        wifiP2pService = WifiP2pService(
            context = applicationContext,
            coroutineScope = pluginScope,
            onGroupInfoAvailable = ::handleGroupInfo
        )

        // 1. Setup Event Channels
        EventChannel(flutterPluginBinding.binaryMessenger, "com.davintech.gideon/p2p_events_peers").setStreamHandler(
            StreamHandler(wifiP2pService.peers, pluginScope) { peers ->
                (peers as List<Peer>).map { it.toMap() }
            }
        )

        EventChannel(flutterPluginBinding.binaryMessenger, "com.davintech.gideon/p2p_events_speaking").setStreamHandler(
            StreamHandler(audioStreamManager.isPeerActivelySpeaking, pluginScope)
        )

        // Combine connection states from WifiP2pService and ConnectionManager
        pluginScope.combine(wifiP2pService.p2pState, connectionManager.connectionState) { p2pEnabled, connectionState ->
            when {
                !p2pEnabled -> ConnectionStatus.WIFI_NOT_ENABLED.name
                connectionState is ConnectionManager.ConnectionState.Connected -> ConnectionStatus.CONNECTED.name
                connectionState is ConnectionManager.ConnectionState.Connecting -> ConnectionStatus.CONNECTING.name
                connectionState is ConnectionManager.ConnectionState.Error -> ConnectionStatus.ERROR.name
                else -> ConnectionStatus.DISCONNECTED.name
            }
        }
            .collect(dartConnectionState)

        EventChannel(flutterPluginBinding.binaryMessenger, "com.davintech.gideon/p2p_events_state").setStreamHandler(
            StreamHandler(dartConnectionState, pluginScope)
        )
    }

    override fun onMethodCall(@NonNull call: MethodCall, @NonNull result: Result) {
        // Permissions check for API calls
        if (!checkPermissions(call.method)) {
            return result.error("PERMISSION_DENIED", "Missing location/Wi-Fi/audio permissions.", null)
        }

        when (call.method) {
            "initialize" -> {
                wifiP2pService.initialize()
                audioStreamManager.initialize()
                result.success(true)
            }
            "startDiscovery" -> {
                wifiP2pService.startDiscovery()
                result.success(true)
            }
            "stopDiscovery" -> {
                wifiP2pService.cancelConnect()
                result.success(true)
            }
            "startServer" -> {
                // In Wi-Fi Direct, the connection request handles if we become the Group Owner (Server).
                // We request a group and wait for the P2P connection to give us the GO IP.
                // We use connectionManager.startServer() when we know we are the GO.
                wifiP2pService.manager?.createGroup(wifiP2pService.channel, object : WifiP2pManager.ActionListener {
                    override fun onSuccess() { result.success(true) }
                    override fun onFailure(reason: Int) { result.error("P2P_ERROR", "Failed to create group: $reason", null) }
                })
            }
            "connectToPeer" -> {
                val address = call.argument<String>("address") ?: return result.error("ARG_ERROR", "Peer address is required.", null)
                wifiP2pService.connect(address)
                result.success(true)
            }
            "disconnect" -> {
                stopAudioStreamingAndConnection()
                result.success(true)
            }
            "startAudioStream" -> {
                val isMuted = call.argument<Boolean>("isMuted") ?: false
                isMutedFlow.value = isMuted
                startAudioStreaming()
                result.success(true)
            }
            "stopAudioStream" -> {
                stopAudioStreaming()
                result.success(true)
            }
            "toggleSpeakerphone" -> {
                audioStreamManager.toggleSpeakerphone()
                result.success(true)
            }
            else -> result.notImplemented()
        }
    }

    private fun checkPermissions(method: String): Boolean {
        // Only require permissions for methods that use sensitive APIs
        return when (method) {
            "startDiscovery", "startServer", "connectToPeer", "initialize" -> hasP2pPermissions()
            "startAudioStream" -> hasAudioPermissions()
            else -> true
        }
    }

    private fun hasP2pPermissions(): Boolean {
        // Check core permissions for P2P
        val locationPerm = ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val wifiStatePerm = ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.ACCESS_WIFI_STATE) == PackageManager.PERMISSION_GRANTED
        val changeWifiStatePerm = ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.CHANGE_WIFI_STATE) == PackageManager.PERMISSION_GRANTED

        // Check NEARBY_WIFI_DEVICES for Android 13+
        val nearbyWifiPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED
        } else true

        return locationPerm && wifiStatePerm && changeWifiStatePerm && nearbyWifiPerm
    }

    private fun hasAudioPermissions(): Boolean {
        return ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }


    private fun handleGroupInfo(hostAddress: InetAddress) {
        val info = wifiP2pService.connectionInfo.value

        // This is triggered when the connection is established and we have the GO IP.
        // If we are the Group Owner, we start the server socket.
        // If we are the client, we start the client socket, connecting to the GO's IP.
        if (info?.isGroupOwner == true) {
            connectionManager.startServer()
        } else {
            connectionManager.startClient(hostAddress.hostAddress)
        }
    }

    private fun startAudioStreaming() {
        if (isAudioStreaming.get()) return

        val connectionState = connectionManager.connectionState.value
        if (connectionState is ConnectionManager.ConnectionState.Connected) {
            audioStreamManager.startStreaming(
                inputStream = connectionState.inputStream,
                outputStream = connectionState.outputStream,
                isMutedFlow = isMutedFlow
            )
            isAudioStreaming.set(true)
        }
    }

    private fun stopAudioStreaming() {
        audioStreamManager.stopStreaming()
        isAudioStreaming.set(false)
    }

    private fun onAudioStreamError() {
        // Handle stream errors by tearing down audio and connection
        stopAudioStreamingAndConnection()
        // Optionally, send a state change to Dart
    }

    private fun stopAudioStreamingAndConnection() {
        stopAudioStreaming()
        connectionManager.stopConnection()
        wifiP2pService.disconnect()
    }

    override fun onDetachedFromEngine(@NonNull binding: FlutterPlugin.FlutterPluginBinding) {
        methodChannel.setMethodCallHandler(null)
        wifiP2pService.cleanup()
        connectionManager.cleanup()
        audioStreamManager.cleanup()
        pluginScope.cancel()
    }
}

enum class ConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR,
    WIFI_NOT_ENABLED,
    NOT_SUPPORTED
}