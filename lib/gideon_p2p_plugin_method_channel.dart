import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

import 'gideon_p2p_plugin_platform_interface.dart';

/// An implementation of [GideonP2pPluginPlatform] that uses method channels.
class MethodChannelGideonP2pPlugin extends GideonP2pPluginPlatform {
  /// The method channel used to interact with the native platform.
  @visibleForTesting
  final methodChannel = const MethodChannel('gideon_p2p_plugin');

  @override
  Future<String?> getPlatformVersion() async {
    final version = await methodChannel.invokeMethod<String>('getPlatformVersion');
    return version;
  }
}
