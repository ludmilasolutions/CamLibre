# Final integration checkpoint — CamLibre 2.0.0 RC (code 11)

Base: 95ee551c14b4cd56bf5b9037b85d3c56ca01de6a.
Feature freeze. No changes to main, no service contracts or external runtime dependencies.

## Implemented
- Live recording button invokes LocalNvrEngine; recording indicator reflects NVR state. Manual recording is conservatively stopped when viewing session ends.
- Foreground schedule evaluator, editable days and times, manual/continuous/scheduled policy selection. Continuous/scheduled recording intentionally stops when the main UI leaves foreground; unattended background is not certified.
- Foreground service start failure returns a denied policy; notification permission required; timeout/destroy requests safe finalization.
- Storage preference propagation, disk floor, temporary-file accounting, periodic storage guard, playback/export retention pins.
- Real visible H.264/H.265 surface motion analysis using small PixelCopy frames, opt-in recording/alerts, owner isolation so an event cannot stop an unrelated recording. No pre-event buffer in this production path; MJPEG motion path and persistent timeline event markers are not certified/complete.
- Production connection/probe gate with explicit opt-in, private VPN evidence and blocking public unencrypted endpoints. No server or relay. VPN routing, Android network context and legacy adapter side channels require device review.
- Encrypted backup through Android document picker, bounded read and authenticated additive import, conflicts skipped rather than overwritten.
- Additional JVM regressions for remote gate, preferences and event ownership.

## Pending release gates
ANDROID_RUNTIME_BLOCKED / HARDWARE_REQUIRED: no emulator or connected authorized Android device; no physical cameras tested. UI interactions, Android Keystore, native MP4, notifications, real VPN and endurance are not certified.
RELEASE_SIGNING_BLOCKED: original private release key not available in this workspace. Debug APK must not replace an existing release installation.
No stable or PRODUCTION_READY declaration. No unattended recording guarantee, no neural detection, no pre-event recording guarantee. No cost incurred for optional paid services.

The previous 116 tests and the new final regressions are run by scripts/run-qa.sh. See local or CI execution logs for authoritative results.
