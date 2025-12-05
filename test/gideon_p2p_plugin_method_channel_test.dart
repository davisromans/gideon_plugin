import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gideon_p2p_plugin/gideon_p2p_plugin_method_channel.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  MethodChannelGideonP2pPlugin platform = MethodChannelGideonP2pPlugin();
  const MethodChannel channel = MethodChannel('gideon_p2p_plugin');

  setUp(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(
      channel,
      (MethodCall methodCall) async {
        return '42';
      },
    );
  });

  tearDown(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(channel, null);
  });

  test('getPlatformVersion', () async {
    expect(await platform.getPlatformVersion(), '42');
  });
}
