enum ConnectionStatus {
  disconnected,
  connecting,
  connected,
  error,
  wifiNotEnabled,
  notSupported,
}

class Peer {
  final String name;
  final String address;
  final String status;
  final bool isGroupOwner;

  Peer({
    required this.name,
    required this.address,
    required this.status,
    required this.isGroupOwner,
  });

  factory Peer.fromMap(Map<String, dynamic> map) {
    return Peer(
      name: map['name'] as String,
      address: map['address'] as String,
      status: map['status'] as String,
      isGroupOwner: map['isGroupOwner'] as bool,
    );
  }
}