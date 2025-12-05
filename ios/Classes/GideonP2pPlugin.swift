import Flutter
import UIKit
import MultipeerConnectivity
import Combine

public class GideonP2pPlugin: NSObject, FlutterPlugin {

  private let methodChannel: FlutterMethodChannel
  private let peerEventChannel: FlutterEventChannel
  private let stateEventChannel: FlutterEventChannel
  private let speakingEventChannel: FlutterEventChannel

  private let multipeerService: MultipeerService
  private let audioStream: AudioStream

  private var peerCancellable: AnyCancellable?
  private var stateCancellable: AnyCancellable?
  private var speakingCancellable: AnyCancellable?

  // MARK: - FlutterPlugin Lifecycle

  public static func register(with registrar: FlutterPluginRegistrar) {
    let instance = GideonP2pPlugin(registrar: registrar)
    registrar.addMethodCallDelegate(instance, channel: instance.methodChannel)
  }

  init(registrar: FlutterPluginRegistrar) {
    self.methodChannel = FlutterMethodChannel(name: "com.davintech.gideon/p2p_methods", binaryMessenger: registrar.messenger())
    self.peerEventChannel = FlutterEventChannel(name: "com.davintech.gideon/p2p_events_peers", binaryMessenger: registrar.messenger())
    self.stateEventChannel = FlutterEventChannel(name: "com.davintech.gideon/p2p_events_state", binaryMessenger: registrar.messenger())
    self.speakingEventChannel = FlutterEventChannel(name: "com.davintech.gideon/p2p_events_speaking", binaryMessenger: registrar.messenger())

    self.multipeerService = MultipeerService()
    self.audioStream = AudioStream()

    super.init()

    // 1. Set up Event Channels
    peerEventChannel.setStreamHandler(PeerStreamHandler(service: multipeerService))
    stateEventChannel.setStreamHandler(StateStreamHandler(service: multipeerService))
    speakingEventChannel.setStreamHandler(SpeakingStreamHandler(service: audioStream))

    // 2. Multipeer Service Data Callback (for incoming audio data)
    multipeerService.onReceiveData = { [weak self] data in
      self?.audioStream.play(data: data)
    }
  }

  public func handle(_ call: FlutterMethodCall, result: @escaping FlutterResult) {

    // Note: For iOS, permissions (Mic, Local Network) are handled by Info.plist and user prompts, not by a specific method call.

    switch call.method {
    case "initialize":
      multipeerService.initialize()
      do {
        try audioStream.initialize()
        result(.success(true))
      } catch {
        result(.error("AUDIO_ERROR", "Failed to initialize audio: \(error.localizedDescription)", nil))
      }

    case "startDiscovery":
      // Starts both browsing and advertising in MCF
      multipeerService.startDiscovery(isHost: false)
      result(.success(true))

    case "stopDiscovery":
      multipeerService.browser?.stopBrowsingForPeers()
      multipeerService.advertiser?.stopAdvertisingPeer()
      result(.success(true))

    case "startServer":
      // Starts advertising only (acts as the host)
      multipeerService.startDiscovery(isHost: true)
      result(.success(true))

    case "connectToPeer":
      guard let args = call.arguments as? [String: Any], let address = args["address"] as? String else {
        return result(.error("ARG_ERROR", "Peer address is required.", nil))
      }
      multipeerService.connect(peerAddress: address)
      result(.success(true))

    case "disconnect":
      multipeerService.cleanup()
      audioStream.stopStreaming()
      result(.success(true))

    case "startAudioStream":
      guard let args = call.arguments as? [String: Any], let isMuted = args["isMuted"] as? Bool else {
        return result(.error("ARG_ERROR", "isMuted argument is required.", nil))
      }

      // Starts audio capture and playback. The sendDataCallback bridges the Mic data to the P2P session.
      audioStream.startStreaming(sendDataCallback: multipeerService.send, isMuted: isMuted)
      result(.success(true))

    case "stopAudioStream":
      audioStream.stopStreaming()
      result(.success(true))

    case "toggleSpeakerphone":
      audioStream.toggleSpeakerphone()
      result(.success(true))

    default:
      result(FlutterMethodNotImplemented)
    }
  }
}

// MARK: - Stream Handlers

private class PeerStreamHandler: NSObject, FlutterStreamHandler {
  private var cancellable: AnyCancellable?
  let service: MultipeerService

  init(service: MultipeerService) {
    self.service = service
  }

  func onListen(withArguments arguments: Any?, eventSink events: @escaping FlutterEventSink) -> FlutterError? {
    cancellable = service.$availablePeers
        .sink { peers in
          let peerMaps = peers.map { peer in
            // Convert Peer struct to a dictionary for Flutter
            return [
              "name": peer.name,
              "address": peer.address,
              "status": peer.status,
              "isGroupOwner": peer.isGroupOwner
            ]
          }
          events(peerMaps)
        }
    return nil
  }

  func onCancel(withArguments arguments: Any?) -> FlutterError? {
    cancellable?.cancel()
    return nil
  }
}

private class StateStreamHandler: NSObject, FlutterStreamHandler {
  private var cancellable: AnyCancellable?
  let service: MultipeerService

  init(service: MultipeerService) {
    self.service = service
  }

  func onListen(withArguments arguments: Any?, eventSink events: @escaping FlutterEventSink) -> FlutterError? {
    cancellable = service.$connectionStatus
        .sink { status in
          events(status.rawValue) // Send enum raw string value
        }
    return nil
  }

  func onCancel(withArguments arguments: Any?) -> FlutterError? {
    cancellable?.cancel()
    return nil
  }
}

private class SpeakingStreamHandler: NSObject, FlutterStreamHandler {
  private var cancellable: AnyCancellable?
  let service: AudioStream

  init(service: AudioStream) {
    self.service = service
  }

  func onListen(withArguments arguments: Any?, eventSink events: @escaping FlutterEventSink) -> FlutterError? {
    cancellable = service.$isPeerSpeaking
        .sink { isSpeaking in
          events(isSpeaking) // Send boolean
        }
    return nil
  }

  func onCancel(withArguments arguments: Any?) -> FlutterError? {
    cancellable?.cancel()
    return nil
  }
}