import MultipeerConnectivity
import os.log

class MultipeerService: NSObject, ObservableObject {
    private let serviceType = "gideon-p2p" // Must be 1-15 lowercase ASCII letters, numbers, and hyphens.
    private let myPeerId = MCPeerID(displayName: UIDevice.current.name)
    private var advertiser: MCNearbyServiceAdvertiser?
    private var browser: MCNearbyServiceBrowser?
    private(set) var session: MCSession?

    private let log = OSLog(subsystem: "com.davintech.gideon", category: "MultipeerService")

    private var isAdvertising: Bool = false
    private var isBrowsing: Bool = false

    // MARK: - Publishers for Flutter Event Channels
    @Published var availablePeers: [Peer] = []
    @Published var connectionStatus: ConnectionStatus = .disconnected

    // Data stream for audio manager to listen to
    var onReceiveData: ((Data) -> Void)?


    func initialize() {
        os_log("MultipeerService Initialized", log: log, type: .debug)
    }


    func startDiscovery(isHost: Bool) {
        guard session == nil else {
            os_log("Session already active, cannot start discovery.", log: log, type: .error)
            return
        }

        if isHost {
            startAdvertising()
        } else {
            startBrowsing()
        }
        connectionStatus = .connecting
    }

    private func startAdvertising() {
        guard !isAdvertising else { return }
        session = MCSession(peer: myPeerId, securityIdentity: nil, encryptionPreference: .none)
        session?.delegate = self

        advertiser = MCNearbyServiceAdvertiser(peer: myPeerId, discoveryInfo: nil, serviceType: serviceType)
        advertiser?.delegate = self
        advertiser?.startAdvertisingPeer()
        isAdvertising = true
        os_log("Started advertising as Host.", log: log, type: .info)
    }

    private func startBrowsing() {
        guard !isBrowsing else { return }
        session = MCSession(peer: myPeerId, securityIdentity: nil, encryptionPreference: .none)
        session?.delegate = self

        browser = MCNearbyServiceBrowser(peer: myPeerId, serviceType: serviceType)
        browser?.delegate = self
        browser?.startBrowsingForPeers()
        isBrowsing = true
        os_log("Started browsing as Client.", log: log, type: .info)
    }

    // MARK: - Connection

    func connect(peerAddress: String) {
        guard isBrowsing, let peerToInvite = availablePeers.first(where: { $0.address == peerAddress }) else {
            os_log("Peer not found or not currently browsing.", log: log, type: .error)
            return
        }

        guard let targetPeerID = browser?.currentPeers.first(where: { $0.displayName == peerToInvite.name }) else {
            os_log("Target PeerID not found in browser list.", log: log, type: .error)
            return
        }

        browser?.invitePeer(targetPeerID, to: session!, withContext: nil, timeout: 30)
        connectionStatus = .connecting
        os_log("Inviting peer: %{public}@", log: log, type: .info, peerToInvite.name)
    }


    func send(data: Data) -> Bool {
        guard let session = session, !session.connectedPeers.isEmpty else { return false }
        do {
            try session.send(data, toPeers: session.connectedPeers, with: .unreliable)
            return true
        } catch {
            os_log("Error sending data: %{public}@", log: log, type: .error, error.localizedDescription)
            connectionStatus = .error
            return false
        }
    }


    func cleanup() {
        advertiser?.stopAdvertisingPeer()
        advertiser?.delegate = nil
        browser?.stopBrowsingForPeers()
        browser?.delegate = nil
        session?.disconnect()
        session?.delegate = nil
        session = nil
        isAdvertising = false
        isBrowsing = false
        availablePeers = []
        connectionStatus = .disconnected
        os_log("MultipeerService cleaned up.", log: log, type: .info)
    }
}

extension MultipeerService: MCNearbyServiceAdvertiserDelegate {
    func advertiser(_ advertiser: MCNearbyServiceAdvertiser, didReceiveInvitationFromPeer peerID: MCPeerID, withContext context: Data?, invitationHandler: @escaping (Bool, MCSession?) -> Void) {
        invitationHandler(true, session)
        os_log("Received and accepted invitation from: %{public}@", log: log, type: .info, peerID.displayName)
    }

    func advertiser(_ advertiser: MCNearbyServiceAdvertiser, didNotStartAdvertisingPeer error: Error) {
        os_log("Advertiser did not start: %{public}@", log: log, type: .error, error.localizedDescription)
        connectionStatus = .error
    }
}

extension MultipeerService: MCNearbyServiceBrowserDelegate {
    func browser(_ browser: MCNearbyServiceBrowser, foundPeer peerID: MCPeerID, withDiscoveryInfo info: [String : String]?) {
        let newPeer = Peer(name: peerID.displayName, address: peerID.displayName, status: "Available", isGroupOwner: false)
        if !availablePeers.contains(where: { $0.address == newPeer.address }) {
            availablePeers.append(newPeer)
            os_log("Found peer: %{public}@", log: log, type: .info, peerID.displayName)
        }
    }

    func browser(_ browser: MCNearbyServiceBrowser, lostPeer peerID: MCPeerID) {
        availablePeers.removeAll(where: { $0.address == peerID.displayName })
        os_log("Lost peer: %{public}@", log: log, type: .info, peerID.displayName)
    }

    // Optional: for error handling
    func browser(_ browser: MCNearbyServiceBrowser, didNotStartBrowsingForPeers error: Error) {
        os_log("Browser did not start: %{public}@", log: log, type: .error, error.localizedDescription)
        connectionStatus = .error
    }
}

extension MultipeerService: MCSessionDelegate {
    func session(_ session: MCSession, peer peerID: MCPeerID, didChange state: MCSessionState) {
        switch state {
        case .connected:
            connectionStatus = .connected
            os_log("Connected to: %{public}@", log: log, type: .info, peerID.displayName)
        case .connecting:
            connectionStatus = .connecting
            os_log("Connecting to: %{public}@", log: log, type: .info, peerID.displayName)
        case .notConnected:
            connectionStatus = .disconnected
            os_log("Disconnected from: %{public}@", log: log, type: .info, peerID.displayName)
            cleanup()
        @unknown default:
            os_log("Unknown state: %d", log: log, type: .error, state.rawValue)
            connectionStatus = .error
        }
    }

    func session(_ session: MCSession, didReceive data: Data, fromPeer peerID: MCPeerID) {
        onReceiveData?(data)
    }

    func session(_ session: MCSession, didReceive stream: InputStream, withName streamName: String, fromPeer peerID: MCPeerID) {
    }

    func session(_ session: MCSession, didStartReceivingResourceWithName resourceName: String, fromPeer peerID: MCPeerID, with progress: Progress) {}
    func session(_ session: MCSession, didFinishReceivingResourceWithName resourceName: String, fromPeer peerID: MCPeerID, at localURL: URL?, withError error: Error?) {}
}