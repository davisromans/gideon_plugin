import 'dart:async';
import 'package:flutter/services.dart';
import 'gideon_p2p_models.dart';

class GideonP2P {
  static const MethodChannel _methodChannel = MethodChannel('com.davintech.gideon/p2p_methods');
  static const EventChannel _peerEventChannel = EventChannel('com.davintech.gideon/p2p_events_peers');
  static const EventChannel _stateEventChannel = EventChannel('com.davintech.gideon/p2p_events_state');
  static const EventChannel _speakingEventChannel = EventChannel('com.davintech.gideon/p2p_events_speaking');

  /// Streams the current list of discovered P2P peers.
  static Stream<List<Peer>> get peersStream =>
      _peerEventChannel.receiveBroadcastStream().map((dynamic data) {
        if (data is List) {
          return data.map((p) => Peer.fromMap(Map<String, dynamic>.from(p))).toList();
        }
        return [];
      });

  /// Streams the current connection state.
  static Stream<ConnectionStatus> get connectionStatusStream =>
      _stateEventChannel.receiveBroadcastStream().map((dynamic state) {
        if (state is String) {
          return ConnectionStatus.values.firstWhere(
                (e) => e.name == state,
            orElse: () => ConnectionStatus.error,
          );
        }
        return ConnectionStatus.error;
      });

  /// Streams the speaking status of the remote peer.
  static Stream<bool> get isPeerSpeakingStream =>
      _speakingEventChannel.receiveBroadcastStream().cast<bool>();

  /// Initializes the native P2P service. Must be called first.
  static Future<void> initialize() async {
    try {
      await _methodChannel.invokeMethod('initialize');
    } on PlatformException catch (e) {
      throw Exception('Failed to initialize P2P service: ${e.message}');
    }
  }

  /// Starts discovering nearby peers (Android: Wi-Fi Direct, iOS: Multipeer Connectivity).
  static Future<void> startDiscovery() async {
    await _methodChannel.invokeMethod('startDiscovery');
  }

  /// Stops the peer discovery process.
  static Future<void> stopDiscovery() async {
    await _methodChannel.invokeMethod('stopDiscovery');
  }

  /// Starts the server/group owner to wait for a connection.
  static Future<void> startServer() async {
    await _methodChannel.invokeMethod('startServer');
  }

  /// Connects as a client to a specific peer address.
  static Future<void> connectToPeer(String address) async {
    await _methodChannel.invokeMethod('connectToPeer', {'address': address});
  }

  /// Disconnects the current P2P connection and cleans up sockets.
  static Future<void> disconnect() async {
    await _methodChannel.invokeMethod('disconnect');
  }

  /// Starts both microphone recording and audio playback streaming over the P2P connection.
  static Future<void> startAudioStream({required bool isMuted}) async {
    await _methodChannel.invokeMethod('startAudioStream', {'isMuted': isMuted});
  }

  /// Stops the audio streaming jobs and releases resources.
  static Future<void> stopAudioStream() async {
    await _methodChannel.invokeMethod('stopAudioStream');
  }

  /// Toggles the speakerphone setting.
  static Future<void> toggleSpeakerphone() async {
    await _methodChannel.invokeMethod('toggleSpeakerphone');
  }
}