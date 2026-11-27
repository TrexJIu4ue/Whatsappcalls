# Verification · ProNovation Call Capture 0.5

Version code 5, Android 14+, package kz.pronovation.capture. The 0.5 debug signature matches Sound Studio 0.4. Android Build Tools verified APK Signature Scheme v2 and 16 KiB ZIP alignment. Both rebuilt ARM64 inference libraries are present. APK SHA-256: 5258937c79fc5cc21e41427e1023a932d58585a3e6208826cdf4958f65680c29.

21 Android project tests passed. The host inference run used the shipped model revisions, the JNI sources compiled for x86-64, and the same 36.84-second stereo demo. Elapsed times include model loading. These are consecutive desktop measurements, one per version; device speed has not been measured.

| Stage | Sound Studio 0.4 | Sound Studio 0.5 |
| --- | ---: | ---: |
| Whisper | 39.82 s | 14.61 s |
| Qwen | 16.90 s | 8.79 s |

The demo card identifies an office chair, a request for Friday, the two-to-four delivery window, a call one hour before delivery and the conditional cancellation. A separate rescheduling example had no manager flag; a price inquiry with no decision had no agreement. Sequential Qwen prompts with shared tokens yielded the correct distinct answers. Some words remain misrecognized on the demo; listening and corrections are available.

## Historical 0.4 checks

The historical APK results below refer to the original 0.4 release, before the Sound Studio interface update.

Tested debug package kz.pronovation.capture, version code 4, target SDK 36. APK SHA-256 95e32e109bdb8cc467a6361f611a467e5575a197925bb47d38746987f3f510aa.
Signature and 16 KiB ZIP alignment validated. The signing certificate matches the supplied 0.3 APK.
Both inference libraries are ARM64 Android 34+ ELF files with 16 KiB LOAD alignment and all six expected JNI entry points.

## Consent update

The connected-call screen shows the spoken notice and both decisions together. The affirmative button attests that the operator read the notice aloud and heard explicit consent. It sends one confirmation scoped to the active call. The negative decision closes consent for that call. The operator can still stop an active recording.

The test suite verified the single affirmation path, refusal, unanswered calls, stale and repeated confirmations, in-flight start after withdrawal, and interruption recovery. APK inspection confirmed the two decision labels and removal of the previous acknowledgement button. Manual verification of the screen and a WhatsApp call on OnePlus 12R is pending.

## Review and design checks

The inference and downloader measurements below are from 0.3. The 0.4 APK contains byte-identical assets and native libraries.

| Check | Actual result | Still needed |
| --- | --- | --- |
| Automated application tests | 19 passed, zero failures or skips. Includes an API 36 Robolectric launcher smoke test. The new tests cover the history v1 → v2 migration, cascade delete, bundled audio on both channels, incomplete model installation and escalation wording. | Install 0.4 on the OnePlus and open each screen. |
| Desktop inference with release inputs | Production Kotlin pipeline and the same JNI sources compiled for x86-64 processed the bundled synthetic stereo WAV with actual Whisper Small Q5_1 and Qwen2.5 1.5B Q4_K_M weights. Detected 13 timed utterances. The card contains the request for a chair on Friday, the agreed delivery window and the conditional cancellation. | Run the ARM64 APK on a real handset, first on the demo and then on a consented call. Runtime, memory use, heat and battery impact on the target are unmeasured. |
| Model provisioning | Model digests and lengths verified. Production downloader resumed an incomplete Whisper download over HTTPS in a desktop JVM, finalized both model files and reported readiness. An 8-byte HTTP range request to the pinned Qwen URL returned the requested bytes. | First download, cancellation, resume and offline relaunch on OxygenOS. |
| Review persistence | Automated tests verified migration, serialization, database persistence and parent/child deletion. A transcript checkpoint precedes Qwen. | Physical playback at evidence timestamps, editing and rerunning the card. |
| Light and dark themes | Compiled white/navy and black/sky Material 3 palettes for surfaces, buttons, text and navigation. The light/dark/system selector uses DataStore. | Physical visual and accessibility inspection. |

A second host inference run used a neutral text transcript about rescheduling a kitchen measurement. The model selected the request and appointment. The customer explicitly said there were no complaints and that the order would not be cancelled. The final card contained no escalation.

The synthetic recording is not a live WhatsApp test. It contains ASR errors, for example “приносили” for “переносили”. Findings quote ASR output. The small model can omit a promise or select a weak quote. Escalation supplements model selection with explicit customer wording and checks common negation patterns. An empty field is inconclusive. A three-minute live hardware demo has not been verified.

## Recording and lifecycle

The user's successful OnePlus 12R test was for the original JemRec. No physical phone, live WhatsApp call or second participant was available for testing this APK.

| Requirement | Result for this build | Remaining acceptance test |
| --- | --- | --- |
| APK builds | PASS. Gradle assembled the debug APK. Android Build Tools validated its v2 signature and APK alignment. ARM64 is present. The upstream ELF page-size check passed for the recorder libraries in the original 0.2 check. | Install the supplied APK on OxygenOS. |
| App launches | PASS in Robolectric with Android API 36. The production MainActivity completed setup and attached a visible window. See emulator outcome below. | Verify launch on the OnePlus. |
| Local Wireless Debugging | IMPLEMENTED, NOT VERIFIED on the target. libadb, Conscrypt and SPAKE2 are packaged. Test results do not include a TLS pairing or handshake on the handset. | Pair using the two separate ports. Enable monitoring. The ready state is sent only after the shell bridge registers its audio policy. |
| Incoming and outgoing WhatsApp calls | IMPLEMENTED, NOT VERIFIED with WhatsApp. Detection uses the sound session after connection, in either direction. It does not classify call direction or display caller details. | Make and answer separate calls. Reject a ringing call. Separately play a voice note. Only connected calls should enter the operator workflow. |
| Consent | PASS in automated tests of the production shell gate and app-side receiver. Cases include no active call, no operator confirmation, refusal, stale tokens, duplicate actions and a restarted process. An unapproved start created no file. | Say the notice and confirm an affirmative reply, then repeat with refusal and silence. |
| Both participants | Stereo packing and separate channel amplitudes PASS on synthetic samples. Actual capture on OnePlus is UNVERIFIED. | Use earpiece mode. Say different phrases in non-overlapping time windows; confirm each is intelligible in its expected channel and the remote participant can hear the operator. |
| Stop and save automatically | PASS when the production receiver is fed an explicit end event. Exactly one completed history entry was created. An operator withdrawal discarded further samples. Actual WhatsApp end detection is UNVERIFIED. | End a recording from the remote phone and check that file duration stops growing. Place another call immediately and confirm fresh consent is required. |
| Local file, playback and history | WAV headers, sample values, alignment, duration, Room insert, idempotent recovery, rename and delete PASS. Media3's actual WAV extractor recognized the file. Device speaker/headphone playback and the Android document-picker export are UNVERIFIED unless expressly listed below. | Listen, search, rename, export, play the exported file, delete and reopen history. |
| Background / screen lock | IMPLEMENTED, UNVERIFIED. Visible foreground monitoring, call notification and call-scoped wake lock. | Test with the app in the background, then screen locked before a call and locked during an approved recording. Unlock to give consent. |
| Reboot and ADB loss | Partial-file recovery, discarded empty files, revoked authorization and saving the received prefix on simulated disconnect PASS. A real reboot, OxygenOS auto-start and reconnection to a changing ADB port are UNVERIFIED. | Disable Wireless Debugging while recording. Re-enable it, inspect the interrupted file, and check for fresh consent. Repeat after restarting the phone. |
| Voice announcement | Automatic WhatsApp uplink announcement is UNSUPPORTED in this build. Manual operator announcement and explicit affirmative response are required. Remote audibility was not measured. | Have the remote participant repeat the company name before confirming consent. |

## Automated tests

The 15 recorder and history tests passed in version 0.4. Seven cover the shell consent gate and stereo packing. Three cover WAV finalization and recovery. Five API 36 Robolectric tests cover the launcher activity, the app's frame receiver, Room/Media3 integration and two-step notification pairing input. The audio and lifecycle events used in host tests are synthetic. The Robolectric tests use host crypto and exercise no pairing code.

## Emulator outcome

During the earlier 0.1 verification a separate AOSP Android 16 x86_64 AVD was started with software CPU emulation because the host has no /dev/kvm. The guest did not report completed boot during a run of over 13 minutes. The run was stopped before adb install or a guest activity launch could be confirmed. The successful launcher result above is the independent Robolectric test.

## Failure behavior and device boundaries

A lost transport, rejected shell policy or lost microphone can interrupt capture. Connection loss does not reuse the previous call token. Reconnecting needs authorized local Wireless Debugging and Wi-Fi. Android/OxygenOS can suspend or stop monitoring; a force-stop may require reopening the app. An audio-session change, including a route change, can end the recording early and require a new acknowledgement. The notification prompt is intended for an operator who can unlock the handset and report the other participant's answer.

Test the exact OxygenOS and WhatsApp versions and audio routes used in deployment. Store their version numbers with the acceptance results. Two non-zero channels alone cannot establish that each contains a different participant.
