import 'package:audiowav/audio_controller.dart';
import 'package:audiowav/reverb_panel.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';

const original = 'com.google.android.apps.youtube.music';
const rvx = 'app.rvx.android.apps.youtube.music';
const sources = [
  {'id': rvx, 'label': 'YouTube Music RVX'},
  {'id': original, 'label': 'YouTube Music (oficial)'},
  {'id': 'com.spotify.music', 'label': 'Spotify'},
];

void main() {
  test('official YouTube Music is the fresh default, preserving saved and active choices', () {
    final audio = AudioController(supported: true);
    audio.state = {
      'captureTargets': sources,
      'captureProbe': {'target': rvx, 'active': false},
    };
    expect(audio.preferredCaptureTarget?['id'], original);
    audio.settings.captureTarget = 'com.spotify.music';
    expect(audio.preferredCaptureTarget?['id'], 'com.spotify.music');
    audio.state['captureProbe'] = {'target': rvx, 'active': true};
    expect(audio.preferredCaptureTarget?['id'], rvx);
    audio.dispose();
  });

  testWidgets(
    'studio starts the original package and retains controls during song pause',
    (tester) async {
      const channel = MethodChannel('audiowav/original-yt-test');
      final calls = <MethodCall>[];
      final state = <String, dynamic>{
        'captureSupported': true,
        'captureTargets': sources,
      };
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
          .setMockMethodCallHandler(channel, (call) async {
            calls.add(call);
            if (call.method == 'startExternalDsp') {
              state['captureProbe'] = {
                'mode': 'dsp',
                'active': true,
                'target': call.arguments,
                'label': 'YouTube Music (oficial)',
                'dspReady': true,
                'signalRecent': false,
                'originalMuted': true,
              };
            }
            return call.method == 'snapshot' ? state : null;
          });
      final audio = AudioController(channel: channel, supported: true)
        ..state = state;
      audio.settings.reverb = 3;
      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: SingleChildScrollView(
              child: ListenableBuilder(
                listenable: audio,
                builder: (_, _) => ReverbPanel(audio: audio),
              ),
            ),
          ),
        ),
      );
      final start = find.text('Activar DSP · YouTube Music (oficial)');
      expect(start, findsOneWidget);
      expect(calls, isEmpty);
      await tester.ensureVisible(start);
      await tester.tap(start);
      await tester.pumpAndSettle();
      expect(
        calls
            .where((call) => call.method == 'startExternalDsp')
            .single
            .arguments,
        original,
      );
      expect(
        find.text('DSP propio · YouTube Music (oficial) · Esperando audio'),
        findsOneWidget,
      );
      final dials = tester.widgetList<ReverbDial>(find.byType(ReverbDial));
      expect(dials, hasLength(12));
      expect(dials.every((dial) => dial.onChanged != null), isTrue);
      expect(tester.takeException(), isNull);
      await tester.pumpWidget(const SizedBox());
      audio.dispose();
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
          .setMockMethodCallHandler(channel, null);
    },
  );
}
