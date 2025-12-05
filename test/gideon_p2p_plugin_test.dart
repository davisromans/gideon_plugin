import 'package:flutter_test/flutter_test.dart';
import 'package:gideon_p2p_plugin/gideon_p2p_plugin.dart';
import 'package:gideon_p2p_plugin/gideon_p2p_plugin_platform_interface.dart';
import 'package:gideon_p2p_plugin/gideon_p2p_plugin_method_channel.dart';
import 'package:plugin_platform_interface/plugin_platform_interface.dart';

class MockGideonP2pPluginPlatform
    with MockPlatformInterfaceMixin
    implements GideonP2pPluginPlatform {

  @override
  Future<String?> getPlatformVersion() => Future.value('42');
}

void main() {
  final GideonP2pPluginPlatform initialPlatform = GideonP2pPluginPlatform.instance;

  test('$MethodChannelGideonP2pPlugin is the default instance', () {
    expect(initialPlatform, isInstanceOf<MethodChannelGideonP2pPlugin>());
  });

  test('getPlatformVersion', () async {
    GideonP2pPlugin gideonP2pPlugin = GideonP2pPlugin();
    MockGideonP2pPluginPlatform fakePlatform = MockGideonP2pPluginPlatform();
    GideonP2pPluginPlatform.instance = fakePlatform;

    expect(await gideonP2pPlugin.getPlatformVersion(), '42');
  });
}
