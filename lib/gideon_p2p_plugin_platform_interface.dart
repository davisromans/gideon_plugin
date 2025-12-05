import 'package:plugin_platform_interface/plugin_platform_interface.dart';

import 'gideon_p2p_plugin_method_channel.dart';

abstract class GideonP2pPluginPlatform extends PlatformInterface {
  /// Constructs a GideonP2pPluginPlatform.
  GideonP2pPluginPlatform() : super(token: _token);

  static final Object _token = Object();

  static GideonP2pPluginPlatform _instance = MethodChannelGideonP2pPlugin();

  /// The default instance of [GideonP2pPluginPlatform] to use.
  ///
  /// Defaults to [MethodChannelGideonP2pPlugin].
  static GideonP2pPluginPlatform get instance => _instance;

  /// Platform-specific implementations should set this with their own
  /// platform-specific class that extends [GideonP2pPluginPlatform] when
  /// they register themselves.
  static set instance(GideonP2pPluginPlatform instance) {
    PlatformInterface.verifyToken(instance, _token);
    _instance = instance;
  }

  Future<String?> getPlatformVersion() {
    throw UnimplementedError('platformVersion() has not been implemented.');
  }
}
