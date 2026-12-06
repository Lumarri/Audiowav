import 'package:audiowav/audio_controller.dart';
import 'package:audiowav/capture_probe_panel.dart';
import 'package:audiowav/reverb_panel.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';

const spotify = 'com.spotify.music';
const youtube = 'app.rvx.android.apps.youtube.music';
const targets = [
  {'id': youtube, 'label': 'YouTube Music RVX'},
  {'id': spotify, 'label': 'Spotify'},
];

void main() {
  testWidgets(
    'Spotify selection is shared and the studio starts Spotify only on request',
    (tester) async {
      const channel = MethodChannel('audiowav/spotify-source');
      final calls = <MethodCall>[];
      final state = <String, dynamic>{
        'captureSupported': true,
        'captureTargets': targets,
        'captureProbe': {
          'active': false,
          'status': 'stopped',
          'target': youtube,
        },
      };
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
          .setMockMethodCallHandler(channel, (call) async {
            calls.add(call);
            if (call.method == 'startExternalDsp') {
              state['captureProbe'] = {
                'active': true,
                'status': 'running',
                'mode': 'dsp',
                'target': call.arguments,
                'label': 'Spotify',
                'dspReady': true,
                'originalMuted': true,
              };
            }
            return call.method == 'snapshot' ? state : null;
          });
      final audio = AudioController(channel: channel, supported: true)
        ..state = state;
      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: SingleChildScrollView(
              child: ListenableBuilder(
                listenable: audio,
                builder: (_, _) => Column(
                  children: [
                    ReverbPanel(audio: audio),
                    CaptureProbePanel(audio: audio),
                  ],
                ),
              ),
            ),
          ),
        ),
      );
      // Choose Spotify from the lower panel. The upper shortcut must follow it.
      final selector = find.byType(DropdownButtonFormField<String>).last;
      await tester.ensureVisible(selector);
      await tester.tap(selector);
      await tester.pumpAndSettle();
      await tester.tap(find.text('Spotify').last);
      await tester.pumpAndSettle();
      expect(calls.map((call) => call.method), ['selectCaptureTarget']);
      expect(audio.settings.captureTarget, spotify);
      expect(find.text('Activar DSP · Spotify'), findsOneWidget);
      final selectors = tester
          .widgetList<DropdownButtonFormField<String>>(
            find.byType(DropdownButtonFormField<String>),
          )
          .where((field) => field.initialValue == spotify);
      expect(selectors, hasLength(2));
      expect(selectors.every((field) => field.initialValue == spotify), isTrue);
      await tester.ensureVisible(find.text('Activar DSP · Spotify'));
      await tester.tap(find.text('Activar DSP · Spotify'));
      await tester.pumpAndSettle();
      expect(
        calls
            .where((call) => call.method == 'startExternalDsp')
            .single
            .arguments,
        spotify,
      );
      expect(find.text('DSP propio · Spotify · En vivo'), findsOneWidget);
      expect(tester.takeException(), isNull);
      await tester.pumpWidget(const SizedBox());
      audio.dispose();
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
          .setMockMethodCallHandler(channel, null);
    },
  );

  test('saved Spotify choice wins over a stopped YouTube probe, with safe fallback after uninstall', () {
    final audio = AudioController(supported: true);
    audio.settings.restore({'captureTarget': spotify});
    audio.state = {
      'captureTargets': targets,
      'captureProbe': {'active': false, 'target': youtube},
    };
    expect(audio.preferredCaptureTarget?['id'], spotify);
    expect(audio.settings.toMap()['captureTarget'], spotify);
    audio.state = {
      'captureTargets': [targets.first],
    };
    expect(audio.preferredCaptureTarget?['id'], youtube);
    audio.state = {
      'captureTargets': targets,
      'captureProbe': {'active': true, 'target': youtube},
    };
    expect(audio.preferredCaptureTarget?['id'], youtube);
    audio.dispose();
  });
}
