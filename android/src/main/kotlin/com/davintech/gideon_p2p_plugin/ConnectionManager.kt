package com.davintech.gideon_p2p_plugin

import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.io.InputStream
import java.io.OutputStream

class ConnectionManager(private val coroutineScope: CoroutineScope) {
    companion object {
        private const val TAG = "ConnectionManager"
        private const val PTT_PORT = 8888
        private const val SOCKET_TIMEOUT = 5000
        private const val SERVER_TIMEOUT = 5000
    }

    sealed class ConnectionState {
        object Disconnected : ConnectionState()
        object Connecting : ConnectionState()
        data class Connected(val socket: Socket, val inputStream: InputStream, val outputStream: OutputStream) : ConnectionState()
        data class Error(val message: String) : ConnectionState()

        fun toDartString(): String = when (this) {
            is Connected -> "connected"
            is Connecting -> "connecting"
            is Disconnected -> "disconnected"
            is Error -> "error"
        }
    }

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val connectionState = _connectionState.asStateFlow()

    private var serverSocket: ServerSocket? = null
    private var clientSocket: Socket? = null
    private var connectionJob: Job? = null
    private var keepAliveJob: Job? = null

    fun startServer() {
        if (connectionJob?.isActive == true) {
            Log.d(TAG, "Server already starting, skipping...")
            return
        }

        Log.d(TAG, "Starting server on port $PTT_PORT with timeout $SERVER_TIMEOUT ms...")

        connectionJob = coroutineScope.launch(Dispatchers.IO) {
            try {
                cleanupSockets()

                serverSocket = ServerSocket(PTT_PORT).apply {
                    reuseAddress = true
                    soTimeout = SERVER_TIMEOUT
                }
                Log.d(TAG, "Server socket created, waiting for connection...")

                _connectionState.value = ConnectionState.Connecting

                val socket = serverSocket?.accept()
                if (socket != null) {
                    Log.d(TAG, "Client connected from: ${socket.inetAddress.hostAddress}")
                    clientSocket = socket
                    _connectionState.value = ConnectionState.Connected(
                        socket,
                        socket.getInputStream(),
                        socket.getOutputStream()
                    )
                    Log.d(TAG, "Server connection established successfully")

                    startKeepAliveMonitoring(socket)
                } else {
                    Log.e(TAG, "Accepted socket is null - timeout or error")
                    _connectionState.value = ConnectionState.Error("Connection timeout")
                }
            } catch (e: java.net.SocketTimeoutException) {
                Log.w(TAG, "Server socket timeout - no connection received")
                if (isActive) {
                    _connectionState.value = ConnectionState.Error("Connection attempt failed (timeout)")
                }
            } catch (e: IOException) {
                if (isActive) {
                    Log.e(TAG, "Server failed: ${e.message}", e)
                    _connectionState.value = ConnectionState.Error("Connection attempt failed: ${e.message}")
                }
            } catch (e: Exception) {
                if (isActive) {
                    Log.e(TAG, "Server error: ${e.message}", e)
                    _connectionState.value = ConnectionState.Error("Connection error: ${e.message}")
                }
            } finally {
                if (_connectionState.value !is ConnectionState.Connected) {
                    cleanupSockets()
                    _connectionState.value = ConnectionState.Disconnected
                }
            }
        }
    }

    fun startClient(hostAddress: String) {
        if (connectionJob?.isActive == true) {
            Log.d(TAG, "Client already connecting, skipping...")
            return
        }

        Log.d(TAG, "Connecting to $hostAddress:$PTT_PORT with timeout $SOCKET_TIMEOUT ms...")

        connectionJob = coroutineScope.launch(Dispatchers.IO) {
            _connectionState.value = ConnectionState.Connecting
            try {
                cleanupSockets()

                val socket = Socket()
                socket.connect(InetSocketAddress(hostAddress, PTT_PORT), SOCKET_TIMEOUT)
                clientSocket = socket
                Log.d(TAG, "Connected to server successfully")
                _connectionState.value = ConnectionState.Connected(
                    socket,
                    socket.getInputStream(),
                    socket.getOutputStream()
                )

                startKeepAliveMonitoring(socket)
            } catch (e: java.net.SocketTimeoutException) {
                if (isActive) {
                    Log.e(TAG, "Connection timeout to $hostAddress")
                    _connectionState.value = ConnectionState.Error("Connection attempt failed (timeout)")
                    stopConnection()
                }
            } catch (e: IOException) {
                if (isActive) {
                    Log.e(TAG, "Connection failed: ${e.message}", e)
                    _connectionState.value = ConnectionState.Error("Connection attempt failed: ${e.message}")
                    stopConnection()
                }
            } catch (e: Exception) {
                if (isActive) {
                    Log.e(TAG, "Connection error: ${e.message}", e)
                    _connectionState.value = ConnectionState.Error("Connection error: ${e.message}")
                    stopConnection()
                }
            }
        }
    }

    private fun startKeepAliveMonitoring(socket: Socket) {
        keepAliveJob?.cancel()
        keepAliveJob = coroutineScope.launch(Dispatchers.IO) {
            try {
                while (isActive && socket.isConnected && !socket.isClosed) {
                    delay(30000)

                    try {
                        if (socket.isConnected) {
                            socket.getOutputStream().write(0x00) // Send a single byte keep-alive
                            socket.getOutputStream().flush()
                        } else {
                            Log.w(TAG, "Socket no longer connected")
                            break
                        }
                    } catch (e: IOException) {
                        Log.e(TAG, "Keep-alive check failed: ${e.message}")
                        break
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Keep-alive monitoring error: ${e.message}")
            } finally {
                if (isActive) {
                    Log.w(TAG, "Keep-alive monitoring detected dead connection")
                    stopConnection()
                }
            }
        }
    }

    fun stopConnection() {
        Log.d(TAG, "Stopping connection")
        connectionJob?.cancel()
        keepAliveJob?.cancel()
        cleanupSockets()
        _connectionState.value = ConnectionState.Disconnected
    }

    private fun cleanupSockets() {
        try {
            serverSocket?.close()
        } catch (e: IOException) {
            Log.e(TAG, "Error closing server socket", e)
        }

        try {
            clientSocket?.close()
        } catch (e: IOException) {
            Log.e(TAG, "Error closing client socket", e)
        }

        serverSocket = null
        clientSocket = null
    }

    fun cleanup() {
        stopConnection()
    }
}