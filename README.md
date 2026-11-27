# ProNovation Call Capture

Учебный репозиторий для практической работы № 6 по Git и GitHub. В основе проекта Android-приложение ProNovation Call Capture 0.5.

Приложение предназначено для локальной записи звонка WhatsApp после явного согласия собеседника и для дальнейшего просмотра и разбора записи на устройстве. Оно хранит записи в WAV, позволяет воспроизводить их, искать в истории и экспортировать. Для знакомства с экраном разбора в проекте есть синтетический демозвонок.

Цель учебного проекта — развить историю записей и спланировать следующие улучшения экспорта и экрана разбора. Состав задач и оценки времени приведены в [PERT.md](PERT.md).

## Сборка и запуск

Используются Kotlin, Java, Jetpack Compose, Room, Media3 и Gradle. Для сборки нужны JDK 21, Android SDK Platform 36 и Build Tools 36.0.0. На Windows распакуйте или клонируйте проект в каталог с латинским путём, например `C:\dev\Whatsappcalls`. Откройте корень репозитория в Android Studio или выполните в PowerShell:

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

В Linux и macOS используется `./gradlew`. APK для отладки будет доступен в `app/build/outputs/apk/debug/app-debug.apk`. Порядок установки и запуска описан в [INSTALL-RU.md](INSTALL-RU.md).

## Документация исходной версии 0.5

Single-APK, local-only WhatsApp call recording for a paired Android handset. Target device: OnePlus 12R running Android 16. The UI is Russian. No remote service or account. See INSTALL-RU.md and VERIFICATION.md for the operator workflow and actual test results.

## Build

Install a full JDK 21 and the Android SDK platform 36, Build Tools 36.0.0 and platform-tools. Use the project's Gradle wrapper (8.11.1), Android Gradle Plugin 8.10.1 and Kotlin 2.1.21. Open the directory containing settings.gradle.kts in Android Studio. Select JDK 21 for Gradle. Studio writes local.properties for the SDK. For a command-line build set ANDROID_HOME and JAVA_HOME. Google Maven, Maven Central, Gradle distributions and JitPack must be reachable for the first build.

    ./gradlew :app:assembleDebug :app:testDebugUnitTest
    gradlew.bat :app:assembleDebug :app:testDebugUnitTest

The first command is for Linux/macOS and the second for Windows. The installable test build is app/build/outputs/apk/debug/app-debug.apk. The debug signing key is machine-local and is not distributed. For managed deployment, create and retain your own release key using Android Studio's Generate Signed Bundle / APK.

## Upstream review and modifications

Input: JemRec 1.3 source archive, SHA-256 b4be500561c5575cbf216f683bfae96959243441543aa1c2fe661a50991f0fec. The user's OnePlus report concerns this upstream version.

| Subsystem | JemRec 1.3 sources | Downstream implementation |
| --- | --- | --- |
| Local ADB identity and pairing | adb/AdbIdentity.kt, adb/AdbTransport.kt, setup/Setup.kt, setup/PairingNotification.kt | Reuses the persistent RSA certificate implementation and libadb SPAKE2/TLS client. Two sequential notification replies for pairing port and PIN, then a separate connection port or local mDNS discovery. Connections are restricted to loopback. |
| Shell lifecycle | recorder/DaemonLauncher.kt, recorder/DaemonClient.kt, shell/Main.java, LoopbackServer.java, Wakes.java | A single authenticated, bidirectional ADB exec stream runs CallBridge from the installed base APK's dex. The process terminates on EOF or a missed lease. No listening service, separate jar installation or off-Wi-Fi shield. |
| Detection and routing | shell/Voip.java, CallWatch.java, Calls.java, CallDecisions.java, calls/VoipCallNotes.kt | Audio mode, voice playback UID and active input session of standard WhatsApp are observed in the shell. Playback and recording callbacks plus polling identify connected calls of either direction. A changed input session ends the old consent. No notification text, call logs, names or ringing-state inference. |
| Capture | shell/Voip.java (Policy, Capture, Pump), Checks.stereo, scrcpy Workarounds/FakeContext | The Android-authorized shell policy copies voice playback, further filtered to the installed WhatsApp UID. It can be registered before a call; audio inputs are opened only after approval. JemRec's non-privacy-sensitive near mic, stereo packing, buffers and skew handling are reused. A silenced WhatsApp input or failed channel ends capture. System capture-policy denial remains effective. |
| Consent and announcements | capture/RecordingMode.kt, calls/RecordPrompt.kt, answering/Greeting.kt, shell/GreetingPlayer.java | ConsentGate lives inside the shell. The app's independent RecordingInbox also checks the local affirmative decision before opening a file. Operator must speak the full prompt and obtain an explicit affirmative response. The fork does not inject into the WhatsApp uplink. |
| Storage and playback | shell/RecordingSession.java, recordings/RecordingSaver.kt, SaveJournal.kt, playback/RecordingPlayer.kt | The fork stores private 48 kHz, 16-bit stereo PCM WAV files, indexed by Room. DataStore persists monitoring and UI preferences. Media3 plays the user's selected local file. Export uses Android's document picker. |
| Recovery | capture/BootReceiver.kt, RecorderKeepAlive.kt, recorder/RecorderLifecycle.kt | User-started visible special-use foreground service, boot receiver for an enabled monitor, bounded reconnect backoff. No previous consent is persisted or resumed. |

The app does not switch ADB modes, change system settings, grant itself permissions, or install a permanent shell daemon. A working authorized ADB connection is required throughout monitoring. Only com.whatsapp is supported. The standard API does not identify individual voices or a call direction in this implementation. Silence diagnostics reflect sample amplitude. A route change can interrupt a recording and require fresh consent.

## Runtime flow

MonitorService connects LocalAdb, starts the shell process and shows the monitoring notification. CallBridge pre-registers the policy and watches the WhatsApp audio session. On detection it creates a new random call token. The call screen prompts the operator to read the Russian notice aloud and wait for an explicit affirmative answer. One tap attests to both actions and requests recording for that token. Refusal or withdrawal closes consent for that session. The app and bridge reject stale or repeated confirmations. The final E frame closes and publishes the WAV. SAVED is shown after the file and metadata have been committed. The shell does not retain audio. There is no pre-roll.

Control and PCM share one stream with bounded length-prefixed frames. App-originated controls contain an opcode and 64-bit token. Shell-originated frames additionally carry a 32-bit length. Ordinary shell logs stay out of the binary channel. Restart, EOF, lost mic, malformed input or storage failure stops the session. Already received complete samples may be salvaged as interrupted. An empty draft is discarded. If the app dies between completing the WAV and inserting the database row, startup reconciles files and rows conservatively. WAV uses about 11.52 MB per minute; its RIFF length limit is just over six hours at this format.

## Code map

- kz/pronovation/capture/ui: Russian Compose application, playback, export and call decisions.
- kz/pronovation/capture/adb: loopback TLS transport and pairing.
- kz/pronovation/capture/monitor: foreground service, ordered decisions, inbound frames, recovery and notifications.
- com/jemcik/jemrec/shell: shell bridge, consent gate, stereo PCM and adapted JemRec capture.
- kz/pronovation/capture/storage: Room metadata, draft recovery and WAV container.
- CaptureApp.kt: state flows, diagnostics, preferences and application-scoped recovery.

## License and rebuildable dependencies

See LICENSE, NOTICE.md (upstream, unmodified), CHANGES-NOTICE.txt and app/src/main/assets/licenses. Only the code and resources used by this fork ship. Upstream site artwork, typefaces and sample call data are absent. The SPAKE2 component has its own LGPL-3.0 terms. Source archives for spake2-java 2.2.1 and its pinned spake2-c submodule are in third_party. To build a modified dependency, unpack the former, populate android/src/main/cpp/spake2-c with the contents of the latter, and build the Android AAR with that project's Gradle wrapper. To relink this app, exclude the spake2-android transitive dependency on the libadb dependency in app/build.gradle.kts and add the rebuilt local AAR using implementation(files(...)). Build and sign the APK with your own key.

## Offline call review

The signed APK includes CPU inference code for ARM64 (ARMv8.2-A with dot product, targeting OnePlus 12R). It also contains a synthetic 37-second stereo demo. Open Recordings, select a call or the demo and run analysis. No ADB session is needed to analyze an existing file. One explicit model download fetches 1,307,406,223 bytes over HTTPS from pinned Hugging Face revisions. File size and SHA-256 are checked before publication. Partial downloads can resume. Do not uninstall to update, as this removes private data.

Whisper Small multilingual Q5_1 recognizes Russian on the two recording channels separately using whisper.cpp 1.7.6. The input is resampled to 16 kHz in bounded windows. Channel names are assigned from the capture layout. After Whisper closes, llama.cpp (commit e5c834f718a32b7584f142799bbf508fddb9021c) runs Qwen2.5-1.5B-Instruct Q4_K_M with constrained decoding. It selects evidence for the topic, customer request and agreement. Explicit escalation signals in customer speech populate the manager flag. Longer transcripts are evaluated in bounded groups. The UI links each selected quote to the original audio. Role assignment, recognition and relevance selection require human review. The app never sends audio or transcripts in model download requests.

Room schema version 2 adds the reviews table and a foreign key with cascade deletion. The transcript is committed before loading the language model. An edited transcript invalidates the existing findings. Analysis runs on demand within the app process. A stopped operation can restart from the most recently committed stage. Native inference may finish the current stage before cancellation takes effect.

Both stripped Android JNI libraries are included in app/src/main/jniLibs. Android Studio and the Gradle wrapper can build the APK without an NDK install. To rebuild these libraries on Linux, install CMake (tested with 3.31.6), Ninja and Android NDK r28c, set ANDROID_NDK_ROOT, then run native/rebuild.sh before the Gradle build. All pinned engine source archives and their digests are in third_party/mobile. Each engine links its own ggml statically behind JNI-only exported symbols.

Runtime and model licenses are in app/src/main/assets/licenses. The synthetic demo uses Piper ru_RU-dmitri-medium and fictitious dialogue. Model source repositories: https://huggingface.co/ggerganov/whisper.cpp and https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF . The corresponding upstream engines are https://github.com/ggml-org/whisper.cpp and https://github.com/ggml-org/llama.cpp .

The optional Java entry point native/tests/ReviewSmoke.java can run the production Kotlin review functions on a desktop JVM. Build each native/CMakeLists.txt engine target for the host without the Android toolchain argument and with a JDK available for JNI. Supply both resulting library directories via java.library.path. Use the compiled debug Kotlin/Java app classes, Kotlin stdlib 2.1.21 and org.json:json:20250107 on the javac/java classpath. Pass the two verified model paths and app/src/main/assets/demo/delivery.dat as arguments. This exercises actual inference, independently of Android UI, recording and device acceptance.
