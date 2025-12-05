import Foundation

enum ConnectionStatus: String {
    case disconnected
    case connecting
    case connected
    case error
    case wifiNotEnabled
    case notSupported
}

struct Peer: Encodable {
    let name: String
    let address: String
    let status: String
    let isGroupOwner: Bool
}