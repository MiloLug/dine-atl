# AOSP code in this fork

Code ported from AOSP, mostly its `platform/frameworks/base`, stays under AOSP's Apache License 2.0
(`LICENSE-APACHE-2.0.txt`), next to the fork's own MIT license (`../LICENSE`). This file lists what this fork
ports and where it came from, for the notices a distribution must carry; `NOTICE-AOSP.txt` is the
attribution notice of frameworks/base's NOTICE file that the license's section 4(d) asks a
distribution to carry. Parts from Skia (`external/skia`) are under its BSD license, `LICENSE-SKIA.txt`.

- A whole-file copy keeps AOSP's header, which also names the AOSP file and tag and says whether
  it is modified.
- A file with ported parts starts with a "Portions Copyright (C) <year> The Android Open Source
  Project" notice that names the AOSP file and tag; the ported blocks are marked
  `/* Copyright (C) <year> The Android Open Source Project */`.
- Upstream ATL's own AOSP copies carry AOSP's header: `grep -rl "The Android Open Source Project"
  src/api-impl` finds them.

A port may come from any AOSP release, newer ones included, and names its tag in its header. A row
that names no other tag is at `android-security-10.0.0_r75`, the tag dine-art's ART is on. What a
note or comment says AOSP does was read at the tag in its header or row, that one when none is
named; another release may differ.
A file at a tag: `curl -s "https://android.googlesource.com/platform/frameworks/base/+/refs/tags/<tag>/<path>?format=TEXT" | base64 -d`.
Paths are relative to `src/api-impl/android/` here and to `frameworks/base` in AOSP unless they
name another project.

| File | AOSP file | Ported |
|---|---|---|
| `content/ActivityNotFoundException.java` | `core/java/android/content/ActivityNotFoundException.java` | the whole file |
| `content/ClipData.java` | `core/java/android/content/ClipData.java` | the whole file; no proto dumps or cross-process URI preparation; an item's intent prints whole |
| `content/ClipDescription.java` | `core/java/android/content/ClipDescription.java` | the whole file; no parceling or proto dumps; the timestamp printed with `String.format`; later API levels' constants |
| `content/ClipboardManager.java` | `core/java/android/content/ClipboardManager.java` | the whole file, one per app over `ATLClipboard`; its change calls come on the app's main thread |
| `text/ClipboardManager.java` | `core/java/android/text/ClipboardManager.java` | the whole file |
| `atl/ATLClipboard.java` | `services/core/java/com/android/server/clipboard/ClipboardService.java` | `setPrimaryClip`'s and `setPrimaryClipInternal`'s rules, `clipboardAccessAllowed`'s `OP_READ_CLIPBOARD` rule (focus from the app's activities, as `isUidFocused`) and its denial log, `hasClipboardText` |
| `content/IntentFilter.java` | `core/java/android/content/IntentFilter.java` | the whole file; no proto dumps; `readFromParcel` fills a filter a subclass made |
| `os/PatternMatcher.java` | `core/java/android/os/PatternMatcher.java` | the whole file; no proto dumps |
| `tests/app-code/intents/` `IntentFilterTest.java`, `PatternMatcherTest.java`, `res/xml/intentfilter.xml` (under the repo root) | `platform/cts`: `tests/tests/content/src/android/content/cts/IntentFilterTest.java`, `tests/tests/os/src/android/os/cts/PatternMatcherTest.java`, `tests/tests/content/res/xml/intentfilter.xml` | the whole files, in the suite's package |
| `os/Parcel.java` | `core/java/android/os/Parcel.java` | the public API's signatures, the `VAL_*` and exception codes, `readParcelableCreator`'s checks and messages, `writeValue`'s order of checks, `writeSerializable` and `readSerializable`, the exception reply protocol; the bytes are ATL's stored layout (big-endian, unaligned, 2-byte string lengths), not AOSP's |
| `os/Binder.java` | `core/java/android/os/Binder.java` | the public API's signatures, `getCallingUidOrThrow`, `attachInterface` to `linkToDeath`, `onTransact`'s interface and dump transactions; one process, no driver |
| `os/IBinder.java` | `core/java/android/os/IBinder.java` | the whole file; default methods beyond `getInterfaceDescriptor`, `queryLocalInterface` and `transact`; no `shellCommand` |
| `os/IMessenger.java` | `core/java/android/os/IMessenger.aidl` | the interface, its descriptor and the oneway protocol of the Stub and Proxy AIDL generates |
| `os/Messenger.java` | `core/java/android/os/Messenger.java` | the whole file; the binder is kept with the Messenger |
| `accounts/` `AccountManagerCallback`, `AccountManagerFuture`, `OnAccountsUpdateListener`, `AccountsException`, `AuthenticatorException`, `OperationCanceledException`, `NetworkErrorException`, `AuthenticatorDescription` | the same files in `core/java/android/accounts/` | the whole files |
| `accounts/Account.java` | `core/java/android/accounts/Account.java` | the whole file; no report of accounts read from a parcel |
| `accounts/AccountManager.java` | `core/java/android/accounts/AccountManager.java`, its extras' names from `ChooseTypeAndAccountActivity.java` | the public API and its tasks over `ATLAccounts`; no hidden calls for other users, shared accounts, grants or other packages; no options passed on |
| `accounts/` `AbstractAccountAuthenticator`, `AccountAuthenticatorActivity`, `AccountAuthenticatorResponse` | the same files in `core/java/android/accounts/` | the whole files; a cast on `Intent.getParcelableExtra`'s result |
| `accounts/` `IAccountManagerResponse` | the `.aidl` file in `core/java/android/accounts/` | the interface's methods; no transactions |
| `atl/ATLAccounts.java` | `services/core/java/com/android/server/accounts/AccountManagerService.java`, `AccountAuthenticatorCache.java`; `core/java/android/content/pm/RegisteredServicesCache.java` | the callers' checks and messages, `resolveAccountVisibility`, the limits, the broadcasts, the authenticator XML's checks and attributes; one user, no authenticator called; an account's removal is broadcast on a visibility change only to an app that lost sight of it |
| `net/Uri.java` | `core/java/android/net/Uri.java` at `android-15.0.0_r36` | the whole file; text parcels through `writeString` and `readString`; no `encodeIfNotEncoded`, `decodeIfNeeded`, `getCanonicalUri` or StrictMode checks |
| `content/` `ContentValues`, `ContentProviderOperation`, `ContentProviderResult`, `SyncResult`, `SyncStats` | the same files in `core/java/android/content/` | the whole files; `Preconditions` and `TextUtils.equals` replaced by plain checks and `Objects` |
| `content/AbstractThreadedSyncAdapter.java` | `core/java/android/content/AbstractThreadedSyncAdapter.java` | the whole file but `ISyncAdapter`: `ContentResolver.requestSync` starts a sync through its binder in the process |
| `content/ContentProvider.java` | `core/java/android/content/ContentProvider.java` | the public API: `query`'s forms (the Bundle one with `QUERY_ARG_SQL_*`), `openFile`'s default, `openAssetFile`, `openFileHelper`, `getStreamTypes`, `openTypedAssetFile`, `openPipeHelper` (a plain thread), `applyBatch`, `call`'s forms, `bulkInsert`, `canonicalize`, `refresh`, `getAuthorityWithoutUserId`, `maybeAddUserId`, `CallingIdentity` with its clear and restore; `onCreate` concrete |
| `content/ContentResolver.java` | `core/java/android/content/ContentResolver.java` | the constants, the public API's signatures and messages (unknown authority or URI, extras checks), `openInputStream`'s and `openOutputStream`'s schemes, `OpenResourceIdResult`, `openTypedAssetFileDescriptor`'s and `getStreamTypes`' checks, `getType`'s catch of a provider's failure, `validateSyncExtrasBundle`, `invalidPeriodicExtras`, `createSqlQueryBundle`, `createSqlSortClause`; the app's own providers only |
| `content/ContentProviderClient.java` | `core/java/android/content/ContentProviderClient.java` | the public API's signatures and null checks; calls run on the caller's thread |
| `content/UriPermission.java` | `core/java/android/content/UriPermission.java` | the whole file; a cast on `Parcel.readParcelable`'s result |
| `atl/ATLPickedFiles.java` | `core/java/android/content/ContentProvider.java`, `core/java/android/provider/DocumentsProvider.java`, `core/java/com/android/internal/content/FileSystemProvider.java`, `core/java/com/android/internal/util/Preconditions.java`, `services/core/java/com/android/server/uri/UriGrantsManagerService.java`, `services/core/java/com/android/server/uri/UriPermission.java` | the read and write denials (a provider that wants MANAGE_DOCUMENTS), `insert`/`update`/`delete`'s answers, `checkFlagsArgument`, take and release of persistable modes and their messages; `getDocumentType`'s last two steps, the extension's type and `application/octet-stream` (`mimeOf`) |
| `webkit/MimeTypeMap.java` | `core/java/android/webkit/MimeTypeMap.java` | the whole file, on libcore's `MimeUtils`; no `remapGenericMimeType` |
| `content/pm/ProviderInfo.java` | `core/java/android/content/pm/ProviderInfo.java`, AOSP 8.1 | `writeToParcel` and `CREATOR` where ATL's fields match |
| `hardware/` `Sensor`, `SensorEvent`, `SensorEventListener`, `SensorEventListener2`, `SensorEventCallback`, `SensorListener`, `TriggerEvent`, `TriggerEventListener`, `SensorAdditionalInfo`, `SensorDirectChannel` | the same files in `core/java/android/hardware/` | the whole files |
| `hardware/SensorManager.java` | `core/java/android/hardware/SensorManager.java` | the whole file; no `@SystemService`, no `createDirectChannel(HardwareBuffer)` (:=general-todo::ATL-195=: in `notes/general-todo.md`); `sensorListGrew` for the test hooks' sensors |
| `hardware/LegacySensorManager.java` | `core/java/android/hardware/LegacySensorManager.java` | the whole file; the default display's rotation at each event for `IWindowManager.watchRotation` |
| `hardware/SystemSensorManager.java` | `core/java/android/hardware/SystemSensorManager.java`; `frameworks/native`: `services/sensorservice/SensorService.cpp`, `SensorEventConnection.cpp` | registration, unregistration, flush, `BaseEventQueue`'s bookkeeping, `SensorEventQueue`, `TriggerEventQueue`, the direct channel checks; the natives call the shared sensor service; no dynamic sensors, data injection or operation parameters; `canAccessSensor` at enable and `noteOpIfRequired` per event, with ATL's app op (a legacy app's review answer withholds a sensor instead of refusing it) and the grant checked again per drain and at a flush |
| `os/Vibrator.java` | `core/java/android/os/Vibrator.java` | the whole file; no `@SystemService` or `@RequiresPermission`; the intensity defaults from `Resources`; a constructor for an app's own vibrator |
| `os/VibrationEffect.java` | `core/java/android/os/VibrationEffect.java` | the whole file; the vibrator HAL's `Effect` and `EffectStrength` values written out; no `@TestApi`; no `get(Uri, Context)` |
| `os/SystemVibrator.java` | `core/java/android/os/SystemVibrator.java` | the whole file, one per app; its binder calls go to the shared vibrator service |
| `os/SystemVibrator.java` | `services/core/java/com/android/server/VibratorService.java` | `vibrate`'s and `cancelVibrate`'s VIBRATE checks, `verifyVibrationEffect`, `getCurrentIntensityLocked` and the kinds `applyVibrationIntensityScalingLocked` scales, at the default intensities, `intensityToEffectStrength`, `Vibration.isHapticFeedback`, `isNotification`, `isRingtone`, `isAlarm`, the fallback effects (`createEffectFromResource`, `createEffectFromTimings`, `getLongIntArray`) |
| `os/SystemVibrator.java` | `services/core/java/com/android/server/policy/PhoneWindowManager.java` | `performHapticFeedback`, `getVibrationEffect`; `config_calendarDateVibePattern`'s value at the tag, which ATL's framework-res lacks |
| `../../shared/vibrator_service.c` (under `src/`) | `services/core/java/com/android/server/VibratorService.java` | `vibrate`'s two rules that keep what plays, `doCancelVibrateLocked`, `startVibrationInnerLocked`, `doVibratorPrebakedEffectLocked`, `doVibratorOn`, `VibrateThread`'s `playWaveform` and `getTotalOnDuration` |
| `view/HapticFeedbackConstants.java` | `core/java/android/view/HapticFeedbackConstants.java` | the whole file |
| `media/AudioAttributes.java` | `media/java/android/media/AudioAttributes.java` | the whole file; no proto dumps; legacy stream types map without audio product strategies |
| `media/AudioFocusRequest.java` | `media/java/android/media/AudioFocusRequest.java` at `android-17.0.0_r2` | the whole file; `getFlags` is public |
| `media/AudioFormat.java` | `media/java/android/media/AudioFormat.java` | the whole file |
| `media/AudioTimestamp.java` | `media/java/android/media/AudioTimestamp.java` | the whole file |
| `media/AudioTrack.java` | `media/java/android/media/AudioTrack.java` | the API: constants, constructors and `Builder` with their checks (`audioParamCheck`, `isMultichannelConfigSupported`, `audioBuffSizeCheck`, `shouldEnablePowerSaving`), `getMinBufferSize`'s checks, the writes' checks and a static track's first load, `play`/`stop`/`pause`/`release`'s states, `setLoopPoints`'s and `setPlaybackHeadPosition`'s checks, `clampGainOrLevel`, `NativePositionEventHandlerDelegate`'s looper; no offload, routing, metrics, presentation or dual-mono |
| `media/AudioTrack.java` | `frameworks/av`: `media/libaudioclient/AudioTrack.cpp`, `AudioSystem.cpp`, `media/libaudioprocessing/include/media/AudioResamplerPublic.h` | the native states: the head 0 while stopped or flushed and from 0 again at a start from either, `stop` keeping the marker and period, `flush` clearing them; `processAudioBuffer`'s marker and period events; `setPosition`'s and `reload`'s next period point; `getTimestamp_l`: none while stopped or flushed or before the head's first frame is heard (the pipeline depth check), the retrograde time and position clamp, `start`'s and `reload`'s reset of the previous timestamp; `latency`; `calculateMinFrameCount` with `sourceFramesNeededWithTimestretch` at speed 1 |
| `../../shared/android_media_AudioTrack.c` (under `src/`) | `core/jni/android_media_AudioTrack.cpp`, `frameworks/av`: `media/libaudioclient/AudioTrack.cpp` | `writeToTrack`: whole frames only, the answer in the caller's units, a static track's data copied to its start |
| `media/AudioRecord.java` | `media/java/android/media/AudioRecord.java` | the API: constants, constructors and `Builder` with their checks (`getChannelMaskFromLegacyConfig`, `audioParamCheck`, `audioBuffSizeCheck`), `getMinBufferSize`'s checks, `startRecording`/`stop`/`release`'s states, the reads' checks; no markers, periods, routing, metrics, microphone info or active configurations |
| `media/AudioRecord.java` | `core/jni/android_media_AudioRecord.cpp`, `frameworks/av`: `media/libaudioclient/AudioRecord.cpp`, `services/audioflinger/AudioFlinger.cpp`, `services/audiopolicy/service/AudioPolicyInterfaceImpl.cpp` | `getMinFrameCount`: twice the device's buffer; `recordingAllowed`: no record without `RECORD_AUDIO`, at `createRecord` and again at `startInput`; `get_buffer_size_in_frames`'s `IllegalStateException` |
| `../../shared/android_media_AudioRecord.c` (under `src/`) | `core/jni/android_media_AudioRecord.cpp`, `frameworks/av`: `media/libaudioclient/AudioRecord.cpp` | `read`: whole frames only, the answer in the caller's units; a direct buffer read as far as its capacity |
| `media/MediaRecorder.java` | `media/java/android/media/MediaRecorder.java` | the constants, the listeners, `getAudioSourceMax`; the calls do nothing (:=general-todo::ATL-387=:) |
| `media/ToneGenerator.java` | `media/java/android/media/ToneGenerator.java` | the constants and signatures; silent |
| `media/ThumbnailUtils.java` | `media/java/android/media/ThumbnailUtils.java` at `android-17.0.0_r2` | `extractThumbnail` and its scaling |
| `media/AudioManager.java` | `media/java/android/media/AudioManager.java`, `media/java/android/media/AudioSystem.java` | the constants, the focus requests' argument checks and answers, `adjustVolume` and `adjustSuggestedStreamVolume`'s forms, `getProperty`'s two keys; the routes, SCO, microphone, mode, sound effect and device members' constants and signatures |
| `media/AudioManager.java` | `services/core/java/com/android/server/audio/AudioService.java` | `MAX_STREAM_VOLUME`, `MIN_STREAM_VOLUME`, the stream and direction checks |
| `media/AudioManager.java` | `packages/SettingsProvider/src/com/android/providers/settings/DatabaseHelper.java` | the default streams the ringer mode affects |
| `media/Ringtone.java` | `media/java/android/media/Ringtone.java` | the whole class but the remote player, the fallback sound (:=general-todo::ATL-337=:), the volume shaper (:=general-todo::ATL-393=:) and the hidden accessors of the Uri, with the local one opened again after a `stop()`; the title without MediaStore's |
| `media/RingtoneManager.java` | `media/java/android/media/RingtoneManager.java` | the constants, `setType`, `inferStreamType`, the previous ringtone's setters, `getRingtone`'s answer to a failure, `isDefault`, `getDefaultType`, `getDefaultUri` |
| `preference/` `CheckBoxPreference`, `EditTextPreference`, `GenericInflater`, `ListPreference`, `MultiCheckPreference`, `MultiSelectListPreference`, `PreferenceCategory`, `PreferenceDataStore`, `PreferenceFragment`, `PreferenceFrameLayout`, `PreferenceGroup`, `PreferenceGroupAdapter`, `SeekBarDialogPreference`, `SeekBarPreference`, `SwitchPreference`, `TwoStatePreference`, `VolumePreference` | the same files in `core/java/android/preference/` | the whole files; annotations ATL lacks dropped; `GenericInflater` caches constructors per app |
| `preference/Preference.java` | `core/java/android/preference/Preference.java` | the whole file |
| `preference/DialogPreference.java`, `preference/PreferenceScreen.java` | the same files in `core/java/android/preference/` | the whole files; a reopened dialog gets no state of its own back |
| `preference/PreferenceActivity.java` | `core/java/android/preference/PreferenceActivity.java` | the whole file; a parcelled `Header` loses its Intent |
| `preference/PreferenceInflater.java`, `preference/PreferenceManager.java`, `preference/RingtonePreference.java` | the same files in `core/java/android/preference/` | the whole files; no `IOException` from `Intent.parseIntent`, credential protected storage is the context's own, a cast |
| `preference/SeekBarVolumizer.java` | `core/java/android/preference/SeekBarVolumizer.java` at `android-8.1.0_r81` | the whole file; holds the `ZEN_MODE_` constants ATL's `Settings` lacks |
| `../com/android/internal/widget/PreferenceImageView.java`, `../com/android/internal/util/CharSequences.java` | `core/java/com/android/internal/widget/PreferenceImageView.java`, `core/java/com/android/internal/util/CharSequences.java` | the whole files |
| `res/framework-res/res/layout/preference_list_content_single.xml` (from dine-atl) | `core/res/res/layout/preference_list_content_single.xml` | the whole file |
| `atl/ATLAudioFocus.java` | `services/core/java/com/android/server/audio/MediaFocusControl.java`, `FocusRequester.java` | one focus stack for the VM's apps, an entry per app and listener: `requestAudioFocus` (`MAX_STACK_SIZE`, `AUDIOFOCUS_FLAG_DELAY_OK`, a request again from the top), `abandonAudioFocus`, `removeFocusStackEntry`, `removeFocusStackEntryOnDeath` for an app's end, `propagateFocusLossFromGain`, `notifyTopOfAudioFocusStack`, `canReassignAudioFocus`, `pushBelowLockedFocusOwners` with the host's interruption as the locked owner; `FocusRequester`'s `focusLossForGainRequest`, `handleFocusLoss` (the framework ducks another app's loser unless it pauses or targets SDK 25 or lower), `handleFocusGain`, `handleFocusGainFromRequest`; no external focus policy, focus followers, `AUDIOFOCUS_FLAG_LOCK`, `forceDuck` or dumps |
| `atl/ATLAudioFocus.java` | `services/core/java/com/android/server/audio/PlaybackActivityMonitor.java` | `duckPlayers`'s refusals (an app with a started SoundPool or a started speech player), `DUCK_VSHAPE`'s end volume, taken at once with no 500 ms ramp; unducking at a gain |
| `media/SoundPool.java` | `media/java/android/media/SoundPool.java` | the API with its checks: the constructors, `Builder`, the `load`s (`load(Context, int)` through `openRawResourceFd`, a descriptor with no length refused), `setOnLoadCompleteListener`'s Looper and the `EventHandler`, `release` |
| `media/SoundPool.java` | `media/jni/soundpool/SoundPool.cpp`, `SoundPoolThread.cpp` | the ids from 1, the streams clamped to 1..32, `play`'s answers, `allocateChannel_l`'s idle channel of the same sample and its steal by priority, `doStop_l`, `done_l`, `pause`/`resume`/`autoPause`/`autoResume`/`stop`, `setVolume` refusing a gain out of 0..1, a decode's end posted as the load's status, -1 for a sample unloaded before its decode; not ported: a load's end reaches the listener's Looper through the app's main thread, a file over 48000 Hz or 8 channels fails with `UNKNOWN_ERROR` (AOSP: `BAD_VALUE`), the rate is clamped to 0.5..2 |
| `media/MediaPlayer.java` | `media/java/android/media/MediaPlayer.java`, `media/jni/android_media_MediaPlayer.cpp`, `frameworks/av`: `media/libmedia/mediaplayer.cpp`, `media/libmediaplayerservice/nuplayer/`, all at `android-16.0.0_r4` | the public API with its checks and exceptions, `EventHandler`, the wake lock, `create`, every `setDataSource`; left out: DRM (`prepareDrm(UUID)` throws as without DRM info) and subtitles (:=general-todo::ATL-407=:), routing, `createVolumeShaper` (:=general-todo::ATL-393=:), the hidden `invoke`, `getMetadata`, `TimeProvider` and RTP calls; `addTimedTextSource` refuses every type and `getMetrics` is empty |
| `src/shared/android_media_MediaPlayer.c` | `media/jni/android_media_MediaPlayer.cpp` | `process_media_player_call`: which failed status throws and which becomes a `MEDIA_ERROR` event |
| `media/PlaybackParams.java`, `media/SyncParams.java` | `media/java/android/media/` the same names | the whole files; `mSet` and `SET_*` are package-private |
| `media/MediaTimestamp.java`, `media/MediaDataSource.java`, `media/TimedMetaData.java` | `media/java/android/media/` the same names | the whole files |
| `media/TimedText.java` | `media/java/android/media/TimedText.java` | `getText` and `getBounds` |
| `media/MediaMetadataRetriever.java` | `media/java/android/media/MediaMetadataRetriever.java`, `media/jni/android_media_MediaMetadataRetriever.cpp` | the public API with its constants, checks and exceptions; http(s) throws (:=general-todo::ATL-389=:), frames are null (:=atl-port::M9=:), as are the keys of :=general-todo::ATL-405=: |
| `speech/tts/TextToSpeech.java` | `core/java/android/speech/tts/TextToSpeech.java` | the public API: the constants, `Engine`, `EngineInfo`, the listeners and their docs, `speak`'s and `setSpeechRate`'s checks, the `LANG_*` answers, languages by ISO 639-2/T and ISO 3166 codes; the engine is the host's, through the shared speech service, so no engine binding, synthesis to a file or earcons |
| `media/session/MediaSession.java` | `media/java/android/media/session/MediaSession.java` | the public members' signatures and argument checks; `Callback`'s methods, empty (`onMediaButtonEvent` without its key handling); `QueueItem`'s constructor checks and getters |
| `media/session/PlaybackState.java` | `media/java/android/media/session/PlaybackState.java` at `android-17.0.0_r2` | the whole file; the values MediaSession reads are public fields |
| `media/MediaMetadata.java` | `media/java/android/media/MediaMetadata.java` at `android-17.0.0_r2` | the whole file; Android 11's parcel form; no `MediaMetadataEditor` keys |
| `media/MediaDescription.java` | `media/java/android/media/MediaDescription.java` at `android-17.0.0_r2` | the whole file; title, subtitle and icon URI are public fields |
| `media/Rating.java` | `media/java/android/media/Rating.java` | the whole file |
| `media/MediaCodec.java` | `media/java/android/media/MediaCodec.java`, `media/jni/android_media_MediaCodec.cpp`, `frameworks/av`: `media/codec2/components/opus/C2SoftOpusDec.cpp` | the constants, `BufferInfo`, `CryptoInfo` with `Pattern`, `OnFrameRenderedListener`, `Callback`, `CodecException`; an output buffer's position and limit from its `BufferInfo` (`validateOutputByteBuffer`), its native byte order, the format change before the first buffer; Opus's pre-skip and preroll dropped as the codec drops them, a packet at 0 after a flush taking the pre-skip (in `atl/ATLMediaCodec.java`); no encoders or input surfaces (:=general-todo::ATL-385=:), crypto (:=general-todo::ATL-407=:), images, metrics or frame rendered events (:=general-todo::ATL-406=:) |
| `media/MediaExtractor.java`, `../../shared/android_media_MediaExtractor.c` (under `src/`) | `media/java/android/media/MediaExtractor.java`, `media/jni/android_media_MediaExtractor.cpp`, `frameworks/av`: `media/libstagefright/NuMediaExtractor.cpp`, all at `android-16.0.0_r4` | the public API with its checks and exceptions; one place per selected track with the earliest next sample first (`fetchAllTrackSamples`), a late selection from the track's start; left out: `setMediaCas`, `getCasInfo`, `getDrmInitData`, `getAudioPresentations` and log sessions; `getPsshInfo` is null (:=general-todo::ATL-407=:), `getMetrics` empty; http(s) throws (:=general-todo::ATL-389=:) |
| `media/MediaCodecInfo.java` | `media/java/android/media/MediaCodecInfo.java` at `android-14.0.0_r1` (16's asks natives for its capabilities, and 15's and 16's read aconfig flags) | the whole file; no limits for DTS, no 32-bit size limit |
| `media/MediaCodecList.java` | `media/java/android/media/MediaCodecList.java`, `frameworks/av`: `media/libstagefright/data/media_codecs_sw.xml`, both at `android-16.0.0_r4` | the whole file, the codecs and their capabilities built from `ATLMediaCodec.types` and the xml's limits |
| `media/Utils.java` | `media/java/android/media/Utils.java` at `android-16.0.0_r4` | the range and parse helpers |
| `../../libandroid/media.c` (under `src/`) | `frameworks/av`: `media/ndk/include/media/NdkMedia{Error,Format,Codec,Extractor}.h` at `android-17.0.0_r2` | the signatures and status codes |
| `content/pm/PlatformPermissions.java` | `core/res/AndroidManifest.xml` | the `<permission>`s' names and base protection levels, as `TABLE`; the command below wrote it |
| `../../shared/sensor_service.c` (under `src/`) | `frameworks/native`: `services/sensorservice/SensorService.cpp`, `SensorEventConnection.cpp` | `enable`'s clamp of the period to the sensor's delays; `flushSensor` skipping a sensor without access; a queue's bound, the 4 KiB socket plus `computeMaxCacheSizeLocked`'s cache without FIFO sensors, dropping the oldest as `appendEventsToCacheLocked` |
| `../../shared/sensor_service.c` (under `src/`) | `frameworks/native`: `libs/sensor/Sensor.cpp` | the reporting mode and the required permission per sensor type |
| `../../backends/device/ios/sensors.m` (under `src/`) | `frameworks/native`: `services/sensorservice/OrientationSensor.cpp` | `TYPE_ORIENTATION`'s azimuth, pitch and roll from the rotation matrix |
| `../../shared/location_service.c` (under `src/`) | `services/core/java/com/android/server/LocationManagerService.java` | `shouldBroadcastSafeLocked`'s first fix, minimum time with its jitter and minimum distance; `applyRequirementsLocked`'s smallest interval; `handleLocationChangedLocked`'s drop of an incomplete fix and its disposal of a spent single request at once; the app op as a withheld request: `applyRequirementsLocked` runs no provider for it, `handleLocationChangedLocked` sets its last broadcast fix before the op check and counts no update |
| `../../shared/location_service.c` (under `src/`) | `location/java/android/location/Location.java` | `computeDistanceAndBearing`'s distance |
| `../../backends/device/desktop-linux/location.c`, `../../backends/device/ios/location.m` (under `src/`) | `services/core/java/com/android/server/location/GnssLocationProvider.java` | `PROPERTIES`, as the gps provider's |
| `location/LocationManager.java` | `location/java/android/location/LocationManager.java`, `services/core/java/com/android/server/LocationManagerService.java`, `services/core/java/com/android/server/location/PassiveProvider.java` | `PassiveProvider.PROPERTIES`; the client's argument checks and its transport per listener with its Looper; the service's resolution levels and their `SecurityException`s, `getProviders`, `getBestProvider`, `createSanitizedRequest` (a coarse app at `LocationFudger`'s 10 min, its fixes not fudged), `isProviderEnabled`'s hidden fused provider, `getLastLocation`'s checks; the app op against the provider's minimum level rather than the record's level at registration; no PendingIntent, NMEA, proximity alert, test provider or GNSS measurement calls |
| `location/Location.java` | `location/java/android/location/Location.java` | the whole file; no `Bundle.setDefusable` on the parcelled extras; `readBundle`'s `ReflectiveOperationException` rethrown as `BadParcelableException` |
| `location/LocationListener.java` | `location/java/android/location/LocationListener.java` | the whole file; `onStatusChanged`, `onProviderEnabled` and `onProviderDisabled` are default methods that do nothing, as in API 30 |
| `location/Criteria.java`, `location/LocationProvider.java` | the same files in `location/java/android/location/` | the whole files |
| `location/LocationRequest.java` | `location/java/android/location/LocationRequest.java` | the whole file; the parcel leaves out the `WorkSource`; no `@RequiresPermission` |
| `os/WorkSource.java` | `core/java/android/os/WorkSource.java` at `android-17.0.0_r2` | the whole file; no proto dumps. AOSP's has no license header either |
| `res/fonts.xml` (under the repo root) | `data/fonts/fonts.xml` at `android-6.0.0_r1` | the whole file, unchanged; AOSP's has no license header either |
| `res/framework-res/` (under the repo root) | `core/res/` | AOSP's resources; the files changed or taken from another release have their own rows. `res/framework-res/NOTICE` is its notice |
| `src/api-impl/com/android/internal/location/ProviderProperties.java` | `location/java/com/android/internal/location/ProviderProperties.java` | the whole file |
| `util/TimeUtils.java` | `core/java/android/util/TimeUtils.java` | `formatDuration(long, StringBuilder)` only, with its helpers and constants |
| `util/ReflectiveProperty.java` | `core/java/android/util/ReflectiveProperty.java` | the whole file |
| `util/NoSuchPropertyException.java` | `core/java/android/util/NoSuchPropertyException.java` | the whole file |
| `net/NetworkCapabilities.java` | `core/java/android/net/NetworkCapabilities.java` | the whole file; no `writeToProto`, `@TestApi` or `@VisibleForTesting`; the uid set parcelled one range at a time; `packBits` and `unpackBits` from `core/java/com/android/internal/util/BitUtils.java` |
| `net/` `NetworkRequest`, `NetworkInfo`, `NetworkSpecifier`, `TransportInfo`, `UidRange`, `StringNetworkSpecifier`, `MatchAllNetworkSpecifier` | the same files in `core/java/android/net/` | the whole files; no `NetworkRequest.writeToProto` |
| `net/Network.java` | `core/java/android/net/Network.java` | the whole file but the socket, DNS and URL methods and the Private DNS bypass (:=general-todo::ATL-200=:); no `writeToProto` |
| `net/LinkProperties.java` | `core/java/android/net/LinkProperties.java` | the interface name, DNS servers, domains, private DNS and MTU, with the copy constructor, `clear`, `equals`, `hashCode`, `toString` and the parcel; no addresses, routes or proxy (:=general-todo::ATL-200=:) |
| `view/FocusFinder.java` | `core/java/android/view/FocusFinder.java` | the whole file; `@TestApi` commented out, `getContext()` for `mContext`, reformatted |
| `view/View.java` | `core/java/android/view/View.java` | most of the file, without documentation; left out are the members no ATL file uses (the public ones: :=general-todo::ATL-322=:), accessibility, autofill, display lists, scroll bars, drag and drop and `ViewRootImpl`; `isShowingLayoutBounds`, `setWindowInsetsAnimationCallback` and the view translation callbacks from `android-13.0.0_r84`; the per-target-SDK switches as API 29 constants; the toolkit node calls, attach, draw, transforms and window hooks are ATL's |
| `view/ViewGroup.java` | `core/java/android/view/ViewGroup.java` | most of the file, without documentation; left out are the members no ATL file uses (the public ones: :=general-todo::ATL-322=:), accessibility, autofill, drag and drop, hover targets, layout animations and transient views; the children's toolkit nodes, attach recursion and `drawChild` are ATL's |
| `view/ViewConfiguration.java` | `core/java/android/view/ViewConfiguration.java` | the whole file without documentation; one configuration per display density, with AOSP 10's values |
| `../../backends/ui/records/ui.c` (under `src/`) | `core/java/android/view/ViewRootImpl.java` | `performTraversals`' order (layout, global layout observers, pre-draw observers, draw), the second layout round for a request made during the first, the observers once after both rounds, and the next frame for what is still requested, a request from the draw or an observer and a cancelled pre-draw (`traverse`) |
| `../../backends/ui/records/ui.c` (under `src/`) | `core/java/android/view/View.java` | `updateDisplayListIfDirty`'s `computeScroll` before an invalidated view's draw (`draw_tree`) |
| `widget/PopupWindow.java` | `core/java/android/widget/PopupWindow.java` | the whole file; no transitions, surface insets, private flags, keyboard shortcuts or accessibility window ids; left to right only |
| `widget/Toast.java` | `core/java/android/widget/Toast.java` | the API, `makeText` with its message view, `setText`, TN's Looper rule and window parameters |
| `widget/Toast.java` | `services/core/java/com/android/server/notification/NotificationManagerService.java` | the toast delays (`SHORT_DELAY`, `LONG_DELAY`) |
| `src/shared/windows.c` | `services/core/java/com/android/server/wm/DisplayPolicy.java` | `layoutWindowLw`'s parent and display frames of a window of a fullscreen task (`window_frames`), `offsetInputMethodWindowLw`'s cut of the content frame at the keyboard (`content_frame`) |
| `src/shared/windows.c` | `core/java/android/view/Gravity.java` | `apply` on one axis, left to right, without `AXIS_CLIP`; `applyDisplay` on one axis |
| `src/shared/media_player_service.c` | `frameworks/av` at `android-16.0.0_r4`: `media/libmedia/mediaplayer.cpp`, `media/libmediaplayerservice/MediaPlayerService.cpp`, `media/libmediaplayerservice/nuplayer/NuPlayerDriver.cpp` | the states each call takes and leaves, with its status; `prepare`'s wait and its error as a status; `notify`'s state changes, also in the error state after a wrong call; one seek at a time with the last wanted one queued; the driver's rewind for a prepare after a stop, no completion while looping, the pause and start by a playback speed; `Client::notify`'s start of the next player. Not as there: a reset or a release ends a waiting `prepare`, a stop drops a queued seek, a failed `prepare` doesn't leave the next one busy, a reset always leaves the idle state |
| `src/shared/media_service.c` | `frameworks/av`: `media/libaudioclient/AudioTrack.cpp`, `AudioTrackShared.cpp` | `write`'s loop: blocking only while the track plays, a pause, a stop or a release returning a blocked write (`ClientProxy::obtainBuffer`'s interrupt); `stop`: a stream track plays out what was written, a static one goes back to its start with no loop; `flush` doing nothing on a static or playing track; `setLoop`'s and `setPosition`'s checks (`MIN_LOOP`), a place at or past a new loop's end moving to the loop's start, a place set at or past the loop's end ending the loop; `StaticAudioTrackServerProxy`'s loop wraps, for the static track's feeder |
| `app/Activity.java` | `core/java/android/app/Activity.java` | most method bodies, without the calls to system services; the `perform*` methods with `ActivityThread`'s super checks (app classes only) and state saves, around `src/shared/activity.c`'s calls; a fragment's request goes out under an int of its own, as the start path carries no `who`; not ported: default key modes, search, voice, assist, autofill, picture-in-picture, saved managed dialogs, results of an IntentSender's start (:=general-todo::ATL-332=:) |
| `app/` `Fragment`, `FragmentManager`, `BackStackRecord`, `FragmentTransaction`, `FragmentHostCallback`, `FragmentController`, `FragmentContainer`, `FragmentManagerNonConfig`, `FragmentState`, `FragmentBreadCrumbs`, `LoaderManager` | the same files in `core/java/android/app/` | the whole files; no `FragmentTransition`: no enter and exit transitions or shared elements (:=general-todo::ATL-329=:); no class cache in `Fragment.instantiate`; the permission rationale from `ATLPermissions`; the bread crumbs' layout built in code; no `DialogFragment` or `ListFragment` (:=general-todo::ATL-333=:) |
| `app/ListActivity.java` | `core/java/android/app/ListActivity.java` | the whole file; the Handler is `Activity`'s |
| `view/LayoutInflater.java` | `core/java/android/view/LayoutInflater.java` | the whole file; no precompiled layouts; the constructor cache is the app's; error positions without the source resource |
| `com/android/internal/policy/PhoneLayoutInflater.java` (under `src/api-impl/`) | `core/java/com/android/internal/policy/PhoneLayoutInflater.java` | the whole file |
| `text/TextUtils.java` | `core/java/android/text/TextUtils.java` | the whole file; text is parceled without its spans and measured by the paint alone (:=general-todo::ATL-330=:); `listEllipsize` doesn't bidi-wrap by locale; no `formatSelectedCount` |
| `animation/` `PropertyValuesHolder`, `Keyframes`, `KeyframeSet`, `IntKeyframeSet`, `FloatKeyframeSet`, `TypeConverter`, `BidirectionalTypeConverter`, `IntEvaluator`, `IntArrayEvaluator`, `FloatArrayEvaluator` | the same files in `core/java/android/animation/` | the whole files; reflection for `PropertyValuesHolder`'s natives |
| `util/` `SuperNotCalledException`, `LogWriter`, `IntProperty` | the same files in `core/java/android/util/` | the whole files |
| `atl/ATLPermissions.java` | `packages/apps/PackageInstaller`: `src/com/android/packageinstaller/permission/ui/GrantPermissionsActivity.java`, `src/com/android/packageinstaller/permission/model/AppPermissionGroup.java`, `res/values/strings.xml` (identical at `android-10.0.0_r47`) | the walk over the requested groups (a user-fixed group skipped, a group with a grant granted with no question), the affected permissions with the ones split from them, the question's buttons ("Deny & don’t ask again" once the group was denied) and their texts, the flags each answer sets and clears; a legacy app's own request cancelled |
| `atl/ATLPermissions.java` | `core/res/res/values/strings.xml` | `permgrouprequest_location`, `permgrouprequest_activityRecognition` and `permgrouprequest_microphone`, without the label's bold |
| `atl/ATLPermissions.java` | `services/core/java/com/android/server/pm/PackageManagerService.java` | `shouldShowRequestPermissionRationale`'s flags |
| `app/Application.java` | `core/java/android/app/Application.java` | the whole file, without `LoadedApk`, `attach`, the autofill client, the `dispatchActivity*` methods (`Activity` walks `collectActivityLifecycleCallbacks`, which answers an array, empty for none) and `dispatchOnProvideAssistData` (assist listeners are kept, never called); `getProcessName` is the package name |
| `app/ActionBar.java` | `core/java/android/app/ActionBar.java` | the API: constants, methods and their defaults, `Tab`, `TabListener`, `LayoutParams`, the listener interfaces; no documentation |
| `graphics/Bitmap.java` | `graphics/java/android/graphics/Bitmap.java` | the API: `Config`, `CompressFormat`, `getDefaultDensity`/`setDefaultDensity` (the device density), `reconfigure`; the checks `checkRecycled`, `checkHardware`, `checkXYSign`, `checkWidthHeight`, `checkPixelAccess`, `checkPixelsAccess` and the methods that make them: `getPixel`, `getPixels`, `setPixel`, `setPixels`, `eraseColor`, `copy`, `copyPixelsToBuffer`'s buffer size, `copyPixelsFromBuffer` with its position, `compress`'s recycled check, `sameAs`; `createScaledBitmap`, the `createBitmap(DisplayMetrics, ...)` overloads, `isPremultiplied`, `scaleFromDensity`, `getScaledWidth`/`Height`; `createBitmap(Bitmap)` returning an immutable source itself |
| `graphics/Bitmap.java` | `core/jni/android/graphics/Bitmap.cpp` | `Bitmap_sameAs`' size, config and alpha type checks; `bitmapCopyTo`'s opaque RGB_565 copy |
| `graphics/Bitmap.java` | `libs/hwui/hwui/Bitmap.cpp`, `external/skia`: `src/core/SkImageInfo.cpp` | `setHasAlpha` keeping RGB_565 opaque (`Bitmap::setAlphaType`, `SkColorTypeValidateAlphaType`) |
| `graphics/Bitmap.java` | `graphics/java/android/graphics/Bitmap.java` | `createBitmap(Bitmap, int, int, int, int, Matrix, boolean)`'s size from the transformed bounds, its translation and its paint |
| `opengl/GLSurfaceView.java` | `opengl/java/android/opengl/GLSurfaceView.java` at `android-17.0.0_r2` | the whole file |
| `opengl/` `GLUtils`, `GLException`, `GLDebugHelper`, `EGLLogWrapper`, `GLErrorWrapper`, `GLLogWrapper`, `GLWrapperBase` | the same files in `opengl/java/android/opengl/` at `android-17.0.0_r2` | the whole files, unmodified |
| `../../api-impl-jni/android_opengl_GLUtils.c` (under `src/`) | `core/jni/android/opengl/util.cpp` at `android-17.0.0_r2` | the formats and types a bitmap may be uploaded as |
| `view/SurfaceView.java` | `core/java/android/view/SurfaceView.java` at `android-4.4.4_r2` | `updateWindow`'s order of callbacks, the holder and its canvas lock |
| `inputmethodservice/InputMethodService.java` | `core/java/android/inputmethodservice/InputMethodService.java` at `android-17.0.0_r2` | the life from `onCreate` to `onStartInputView`, the window's setup, the public members kept; no fullscreen editor, no manager service |
| `app/NativeActivity.java` | `core/java/android/app/NativeActivity.java` at `android-17.0.0_r2` | the whole file; the surface from a `SurfaceView`, the library from `nativeLibraryDir`, no class loader or linker namespace passed on |
| `../../api-impl-jni/android_app_NativeActivity.c` (under `src/`) | `core/jni/android_app_NativeActivity.cpp` at `android-17.0.0_r2` | the natives and the calls of `ANativeActivity` |
| `../../api-impl-jni/native_activity.h` (under `src/`) | `frameworks/native`: `include/android/native_activity.h` at `android-17.0.0_r2` | the whole file |
| `graphics/drawable/ScaleDrawable.java` | `graphics/java/android/graphics/drawable/ScaleDrawable.java` | the whole file without documentation, theme attributes and `getOpacity` |
| `graphics/drawable/RotateDrawable.java` | `graphics/java/android/graphics/drawable/RotateDrawable.java` | the whole file without documentation and theme attributes |
| `graphics/drawable/Drawable.java` | `graphics/java/android/graphics/drawable/Drawable.java`, `DrawableInflater.java` | the whole file without documentation; `DrawableInflater`'s tag table; a concrete class whose native paintable the toolkits show |
| `../../shared/ninepatch.c` (under `src/`) | `core/jni/android/graphics/NinePatchPeeker.cpp` (2011), `libs/androidfw/ResourceTypes.cpp` (2008), `core/jni/android/graphics/NinePatch.cpp` (2006) | `NinePatchPeeker::readChunk`; `Res_png_9patch`'s `deserialize`, `fill9patchOffsets` and `fileToDevice`; `validateNinePatchChunk` |
| `app/ContextImpl.java` | `core/java/android/app/Instrumentation.java` | the text of `checkStartActivityResult`'s messages for `START_CLASS_NOT_FOUND` and `START_INTENT_NOT_RESOLVED`; the block marked in the file |
| `app/ContextImpl.java` | `core/java/android/app/ContextImpl.java` | `setTheme`, `getTheme` and `initializeTheme` over `mTheme` and `mThemeResource`; the null checks of `createConfigurationContext`, `createDisplayContext` and `bindService`, `createPackageContext`'s message; the blocks marked in the file |
| `app/ContextImpl.java` | `core/java/android/app/SystemServiceRegistry.java` at `android-17.0.0_r2` | the order of `newService`'s names |
| `content/Context.java` | `core/java/android/content/Context.java` | the constants and the public API's signatures |
| `content/Context.java` | `core/java/android/app/ContextImpl.java` | `checkMode`, `makeFilename`, `moveFiles` (a move for the copy), `moveSharedPreferencesFrom`, `deleteSharedPreferences`, `openOrCreateDatabase`, `getDatabasePath`, `getDataDir`'s message, the permission checks' answers outside a binder call, `enforce`, `checkUriPermission`'s permission form, `uriModeFlagToString` and `enforceForUri` with their messages; the blocks marked in the file |
| `content/Context.java` | `core/java/android/app/SystemServiceRegistry.java` | the class of each service name, as `getSystemServiceName` |
| `content/Context.java` | `core/java/android/os/HandlerExecutor.java` | `getMainExecutor`'s rejection message |
| `atl/ATLLoadedApp.java` | `core/java/android/app/ContextImpl.java`, `ActivityThread.java`, `LoadedApk.java` | `enforce`'s message for the calling-or-self case; the messages for a component that can't be instantiated, created, bound to or started |
| `app/WallpaperManager.java` | `services/core/java/com/android/server/wallpaper/WallpaperManagerService.java` | `setWallpaper`'s order (`SET_WALLPAPER`, then no write when setting has no effect) and `checkPermission`'s message |
| `atl/ATLShell.java` | `packages/apps/Browser2`: `AndroidManifest.xml` | the MIME types of the browser's typed http(s) VIEW filter |
| `atl/ATLShell.java` | `packages/apps/DocumentsUI`: `AndroidManifest.xml`, `src/com/android/documentsui/base/State.java`, `src/com/android/documentsui/picker/PickActivity.java`, `src/com/android/documentsui/picker/ActionHandler.java` | `atl.picker`'s filters (PickActivity's); the accepted MIME types (`initAcceptMimes`, `includeState`'s `*/*` for an intent with no type); the result Intent of a pick and its FLAG_GRANT_* flags (`onPickFinished`) |
| `widget/ImageView.java` | `core/java/android/widget/ImageView.java` | the whole file, without documentation, accessibility, view debug hooks, `isOpaque`, the pre-N stream density compatibility and `ImageDecoder` (a URI's drawable comes from `Drawable.createFromStream`); a toolkit image node shows the drawable, and `onDraw`'s body is `atlDrawContent`; the target SDK checks are asked per view |
| `text/Editable.java` | `core/java/android/text/Editable.java` | the whole file |
| `text/Html.java` | `core/java/android/text/Html.java` | the whole file; a missing image is an empty `ColorDrawable` |
| `src/api-impl/org/ccil/cowan/tagsoup/` | `external/tagsoup`: `src/org/ccil/cowan/tagsoup/` | the 12 files Html's parser needs, unchanged (TagSoup's own Apache 2.0 headers; its NOTICE is the license text alone) |
| `text/style/` | `core/java/android/text/style/` | `CharacterStyle`, `MetricAffectingSpan`, `ForegroundColorSpan`, `BackgroundColorSpan`, `UnderlineSpan`, `StrikethroughSpan`, `ScaleXSpan`, `SuperscriptSpan`, `SubscriptSpan`, `StyleSpan`, `ClickableSpan`, `URLSpan`: their constructors, getters and `updateDrawState` / `updateMeasureState`, without parcelling; `AlignmentSpan`, `BulletSpan`, `QuoteSpan` without drawing |
| `text/InputType.java` | `core/java/android/text/InputType.java` | the whole file |
| `text/InputFilter.java` | `core/java/android/text/InputFilter.java` | the whole file; `AllCaps` upper-cases with `String.toUpperCase` (no ICU `CaseMap`) and keeps spans only when the length stays |
| `widget/TextView.java` | `core/java/android/widget/TextView.java` | written for ATL over a toolkit text node; from AOSP: attribute and text appearance reading (but a default style's appearance doesn't set `textAllCaps`: `ToggleButton` would upper-case where `Button`, which has no style here, doesn't), the `setText` overloads, `append` and the `ChangeWatcher`, the listeners and filters, `setHint`, `setTypeface`, the text colours, the compound drawable setters and callbacks, the line, pixel and single-line setters, `setGravity`'s normalisation, `setTextIsSelectable`, `getUrls`, `clearComposingText`, the movement method, input types and `onEditorAction`. Left out: AOSP's own text layout and drawing, `Editor` (selection handles, action modes, cursor, error popup), marquee, auto size, input filters on a plain view's text, spans for the transformation, saved state and accessibility |
| `widget/TextView.java` | `core/java/android/widget/Editor.java` | `setError`'s stored error |
| `text/method/KeyListener.java` | `core/java/android/text/method/KeyListener.java` | the whole file |
| `text/method/NumberKeyListener.java` | `core/java/android/text/method/NumberKeyListener.java` | the filter: `getAcceptedChars`, `filter`, `ok`, `addDigits`, `addFormatCharsFromSkeleton(s)`, `addAmPmChars`, `collectionToArray`; no key handling (`lookup`, `onKeyDown`). No view calls a key listener: hardware keys reach the toolkit's field |
| `text/method/DigitsKeyListener.java` | `core/java/android/text/method/DigitsKeyListener.java` | the whole file without `@GuardedBy` |
| `text/method/DialerKeyListener.java` | `core/java/android/text/method/DialerKeyListener.java` | the whole file without `lookup` |
| `text/method/DateKeyListener.java`, `TimeKeyListener.java`, `DateTimeKeyListener.java` | `core/java/android/text/method/` at android-10.0.0_r47 | the whole files without `@GuardedBy` |
| `src/api-impl/com/android/internal/util/ArrayUtils.java` | `core/java/com/android/internal/util/ArrayUtils.java` | `contains(char[], char)`, `containsAll(char[], char[])` |
| `security/keystore/AndroidKeyStoreProvider.java` | `keystore/java/android/security/keystore/AndroidKeyStoreProvider.java` | the whole file: the KeyStore and the AES and HMAC key generators (no key pairs, key factories or DESede), `install()` alone of its methods |
| `security/keystore/AndroidKeyStoreBCWorkaroundProvider.java` | `keystore/java/android/security/keystore/AndroidKeyStoreBCWorkaroundProvider.java` | the whole file: AES ciphers and HMACs (no DESede, RSA, EC or signatures) |
| `security/keystore/AndroidKeyStoreKey.java`, `AndroidKeyStoreSecretKey.java` | `keystore/java/android/security/keystore/` | the whole files; a key names its app by package, not uid, and carries its stored bytes |
| `security/keystore/AndroidKeyStoreCipherSpiBase.java`, `AndroidKeyStoreUnauthenticatedAESCipherSpi.java`, `AndroidKeyStoreAuthenticatedAESCipherSpi.java` | `keystore/java/android/security/keystore/` (the same three) | init's opmode and key checks; the modes and paddings with their IV and tag rules and messages; GCM's 12-byte IV. Bouncy Castle does the cipher work with the key's bytes |
| `security/keystore/AndroidKeyStoreHmacSpi.java` | `keystore/java/android/security/keystore/AndroidKeyStoreHmacSpi.java` | the algorithms and init's checks; Bouncy Castle's MAC with the key's bytes |
| `security/keystore/AndroidKeyStoreKeyGeneratorSpi.java` | `keystore/java/android/security/keystore/AndroidKeyStoreKeyGeneratorSpi.java` | the AES and HMAC generators, their default sizes and init's checks; of the spec, the alias, the size and StrongBox; no DESede |
| `security/keystore/KeyProperties.java` | `keystore/java/android/security/keystore/KeyProperties.java` | the whole file without the conversions to and from keymaster's values |
| `security/keystore/KeyGenParameterSpec.java`, `KeyProtection.java` | `keystore/java/android/security/keystore/` | the whole files, `GateKeeper`'s and `KeyStore`'s constants inline |
| `security/keystore/StrongBoxUnavailableException.java`, `SecureKeyImportUnavailableException.java` | `keystore/java/android/security/keystore/` | the whole files without an `android.security.KeyStoreException` cause |
| `security/keystore/UserAuthArgs.java`, `ArrayUtils.java`, `Utils.java`, `KeyExpiredException.java`, `KeyNotYetValidException.java`, `KeyPermanentlyInvalidatedException.java`, `UserNotAuthenticatedException.java`, `UserPresenceUnavailableException.java` | `keystore/java/android/security/keystore/` | the whole files |
| `annotation/FlaggedApi.java` | `platform/frameworks/libs/modules-utils`'s `java/android/annotation/FlaggedApi.java` at `android-17.0.0_r2` | the whole file |
| `annotation/StringDef.java`, `annotation/TestApi.java` | `core/java/android/annotation/` | the whole files |
| `animation/` `AnimatorListenerAdapter`, `ArgbEvaluator`, `Keyframe`, `TypeEvaluator` | the same files in `core/java/android/animation/` | the whole files |
| `animation/TimeAnimator.java` | `core/java/android/animation/TimeAnimator.java` at `android-17.0.0_r2` | the whole file |
| `annotation/` `AnyRes`, `ColorInt`, `DrawableRes`, `FloatRange`, `IntRange`, `NonNull`, `Nullable`, `SdkConstant`, `StringRes`, `SystemApi`, `TargetApi`, `Widget` | the same files in `core/java/android/annotation/` | the whole files |
| `content/` `AsyncQueryHandler`, `ContentUris`, `Loader`, `MutableContextWrapper`, `ServiceConnection`, `UriMatcher` | the same files in `core/java/android/content/` | the whole files |
| `content/res/` `StringBlock`, `XmlBlock` | the same files in `core/java/android/content/res/` | the whole files |
| `content/res/AssetManager.java` | `core/java/android/content/res/AssetManager.java` | `AssetInputStream`; the opens' exceptions (`open`, `openFd`, `openNonAsset`, `openNonAssetFd`, `openXmlBlockAsset`, `openXmlResourceParser`), `list`, `getResourceValue`, `getResourceText`, `getResourceBagText`, `getResourceTextArray`, `getThemeValue`, `getPooledString` (AOSP's `getPooledStringForCookie`); `ACCESS_*` |
| `../../api-impl-jni/android_content_res_AssetManager.c` (under `src/`) | `core/jni/android_util_AssetManager.cpp` | `NativeSetConfiguration`, `NativeOpenXmlAsset`, the `NativeAsset*` natives (the seek's whence), `CopyValue`, `NativeGetResourceValue`, `NativeGetResourceBagValue`, `NativeGetResourceStringArray`, `NativeGetResourceStringArrayInfo`, `NativeGetResourceIntArray`, `NativeGetResourceArray`, `ToFormattedResourceString`, `NativeApplyStyle`, `NativeResolveAttrs`, `NativeRetrieveAttributes`, `NativeThemeGetAttributeValue` |
| `content/res/Resources.java` | `core/java/android/content/res/Resources.java` at `android-17.0.0_r2` | the whole file; no loaders, fonts, movies, preloading or `ResourcesManager`; its own `ResourcesImpl` per instance; an unforced style that is applied again keeps its place in `ThemeKey` |
| `content/res/ResourcesImpl.java` | `core/java/android/content/res/ResourcesImpl.java` at `android-17.0.0_r2` | the whole file; no preloading, fonts or display adjustments; any change drops all drawables and colors; drawables inflated with their theme; `rebase` onto a fresh native theme |
| `content/res/TypedArray.java` | `core/java/android/content/res/TypedArray.java` at `android-17.0.0_r2` | the whole file; no fonts; literal strings loaded when the array is made |
| `content/res/Configuration.java` | `core/java/android/content/res/Configuration.java` at `android-17.0.0_r2` | the whole file; no window configuration, grammatical gender, proto, XML or qualifier strings |
| `content/res/` `ColorStateList`, `GradientColor` | the same files in `core/java/android/content/res/` at `android-17.0.0_r2` | the whole files; no proto members |
| `content/res/` `DrawableCache`, `ThemedResourceCache` | the same files in `core/java/android/content/res/` at `android-13.0.0_r84` | the whole files |
| `content/res/AssetFileDescriptor.java` | `core/java/android/content/res/AssetFileDescriptor.java` | the whole file |
| `content/res/CompatibilityInfo.java` | `core/java/android/content/res/CompatibilityInfo.java` | the whole file; no window layout translation |
| `../../../res/framework-res/res/values/attrs.xml` (`res/` under the repo root) | `core/res/res/values/attrs.xml` of `base-3d916f71` | the whole file, unchanged |
| `../../../res/framework-res/res/values/symbols.xml` (`res/` under the repo root) | `core/res/res/values/symbols.xml` of `base-3d916f71` | the whole file without the symbols whose resource this tree lacks |
| `../../../res/framework-res/AndroidManifest.xml` (`res/` under the repo root) | `core/res/AndroidManifest.xml` of `base-3d916f71` | `ACCESS_BACKGROUND_LOCATION`, `ACTIVITY_RECOGNITION` and the section of removed permissions |
| `../../../res/framework-res/res/values/public-final.xml` (`res/` under the repo root) | `core/res/res/values/public-final.xml` of `base-3d916f71` | up to the end of version S |
| `content/pm/Signature.java` | `core/java/android/content/pm/Signature.java` | the whole file |
| `content/pm/PackageUserState.java` | `core/java/android/content/pm/PackageUserState.java` at `android-4.4.4_r2` | the whole file |
| `database/` `AbstractWindowedCursor`, `ContentObservable`, `MergeCursor`, `Observable`, `StaleDataException` | the same files in `core/java/android/database/` | the whole files |
| `database/sqlite/DatabaseObjectNotClosedException.java` | `core/java/android/database/sqlite/DatabaseObjectNotClosedException.java` | the whole file |
| `graphics/` `Insets`, `Xfermode` | the same files in `graphics/java/android/graphics/` | the whole files |
| `graphics/` `Outline`, `Point`, `PointF` | the same files in `graphics/java/android/graphics/` at `android-13.0.0_r84` | the whole files |
| `graphics/ColorMatrix.java` | `graphics/java/android/graphics/ColorMatrix.java` at `android-4.4.4_r2` | the whole file |
| `graphics/drawable/` `Animatable`, `Animatable2` | the same files in `graphics/java/android/graphics/drawable/` | the whole files |
| `graphics/drawable/shapes/` `OvalShape`, `PathShape`, `RectShape`, `Shape` | the same files in `graphics/java/android/graphics/drawable/shapes/` | the whole files |
| `graphics/drawable/shapes/RoundRectShape.java` | `graphics/java/android/graphics/drawable/shapes/RoundRectShape.java` at `android-11.0.0_r48` | the whole file |
| `graphics/fonts/FontVariationAxis.java` | `graphics/java/android/graphics/fonts/FontVariationAxis.java` | the whole file |
| `hardware/GeomagneticField.java` | `core/java/android/hardware/GeomagneticField.java` at `android-13.0.0_r84` | the whole file |
| `hardware/camera2/CameraAccessException.java` | `core/java/android/hardware/camera2/CameraAccessException.java` | the whole file |
| `location/GpsSatellite.java` | `location/java/android/location/GpsSatellite.java` | the whole file |
| `media/MediaFormat.java` | `media/java/android/media/MediaFormat.java` | the whole file |
| `net/` `UriCodec`, `UrlQuerySanitizer` | the same files in `core/java/android/net/` | the whole files |
| `opengl/` `GLES20`, `GLU` | the same files in `opengl/java/android/opengl/` | the whole files |
| `opengl/Matrix.java` | `opengl/java/android/opengl/Matrix.java` at `android-15.0.0_r36` | the whole file |
| `os/` `BadParcelableException`, `ConditionVariable`, `CountDownTimer`, `DeadObjectException`, `IInterface`, `ParcelFormatException` | the same files in `core/java/android/os/` | the whole files |
| `os/` `MemoryFile`, `SystemClock` | the same files in `core/java/android/os/` at `android-4.4.4_r2` | the whole files |
| `provider/` `BaseColumns`, `Column`, `UserDictionary` | the same files in `core/java/android/provider/` | the whole files |
| `speech/tts/` `Voice` | the same file in `core/java/android/speech/tts/` | the whole files |
| `text/` `Annotation`, `AutoText`, `GetChars`, `Selection`, `Spannable`, `Spanned`, `TextDirectionHeuristic`, `TextDirectionHeuristics` | the same files in `core/java/android/text/` | the whole files |
| `text/` `SpannableString`, `SpannableStringInternal`, `SpannedString` | the same files in `core/java/android/text/` at `android-4.4.4_r2` | the whole files |
| `text/method/` `MovementMethod`, `TransformationMethod` | the same files in `core/java/android/text/method/` | the whole files |
| `text/style/` `DynamicDrawableSpan`, `ParagraphStyle`, `UpdateAppearance`, `UpdateLayout`, `WrapTogetherSpan` | the same files in `core/java/android/text/style/` | the whole files |
| `text/style/LineHeightSpan.java` | `core/java/android/text/style/LineHeightSpan.java` at `android-9.0.0_r46` | the whole file |
| `util/` `AndroidException`, `AndroidRuntimeException`, `Base64`, `Base64InputStream`, `Base64OutputStream`, `DebugUtils`, `FloatMath`, `JsonWriter`, `LongSparseArray`, `LruCache`, `Pair`, `Pools`, `SparseArray`, `SparseBooleanArray`, `SparseIntArray`, `SparseLongArray`, `StateSet`, `StringBuilderPrinter`, `UtilConfig`, `XmlPullAttributes` | the same files in `core/java/android/util/` | the whole files |
| `util/` `ArraySet`, `MathUtils` | the same files in `core/java/android/util/` at `android-13.0.0_r84` | the whole files |
| `util/Patterns.java` | `core/java/android/util/Patterns.java` at `android-14.0.0_r29` | the whole file |
| `util/` `ArrayMap`, `MapCollections`, `Xml` | the same files in `core/java/android/util/` at `android-4.4.4_r2` | the whole files |
| `view/` `ContextMenu`, `InflateException`, `SoundEffectConstants`, `ViewManager` | the same files in `core/java/android/view/` | the whole files |
| `view/Gravity.java` | `core/java/android/view/Gravity.java` at `android-4.4.4_r2` | the whole file |
| `view/animation/` `Interpolator`, `Transformation` | the same files in `core/java/android/view/animation/` | the whole files |
| `view/inputmethod/` `ExtractedTextRequest`, `InputBinding`, `InputMethodSession` | the same files in `core/java/android/view/inputmethod/` | the whole files |
| `webkit/` `ServiceWorkerClient`, `ValueCallback`, `WebResourceRequest`, `WebResourceResponse` | the same files in `core/java/android/webkit/` | the whole files |
| `widget/` `ExpandableListConnector`, `ExpandableListPosition`, `Filter`, `FilterQueryProvider`, `Filterable`, `ListAdapter`, `Scroller`, `SectionIndexer`, `TextSwitcher`, `ThemedSpinnerAdapter`, `ViewSwitcher` | the same files in `core/java/android/widget/` | the whole files |
| `widget/OverScroller.java` | `core/java/android/widget/OverScroller.java` at `android-13.0.0_r84` | the whole file |
| `graphics/drawable/BitmapDrawable.java` | `graphics/java/android/graphics/drawable/BitmapDrawable.java` | `BitmapState`, the constructors (decoding through `BitmapFactory`), `draw` (at the origin under a translation), tile modes and their shader, gravity, mirroring, the tint, `mutate`, `inflate`'s attributes, `getOpacity`; no density scaling, mipmaps, theme attributes or optical insets |
| `graphics/drawable/Icon.java` | `graphics/java/android/graphics/drawable/Icon.java` | the `TYPE_*` constants, the factories for resources, bitmaps, data and file paths with their getters, `loadDrawable`, `toString`; no parceling, streams or content URIs |
| `location/Geocoder.java` | `location/java/android/location/Geocoder.java` | the constructors' and lookups' argument checks |
| `os/Debug.java` | `core/java/android/os/Debug.java` | `MemoryInfo`'s fields, totals and `getMemoryStat(s)`, the method tracing calls and `fixTracePath` (a relative path under the shared storage directory), `InstructionCount` |
| `os/Environment.java` | `core/java/android/os/Environment.java` | the `DIRECTORY_*` and `MEDIA_*` constants, `getDirectory` |
| `os/PowerManager.java` | `core/java/android/os/PowerManager.java` | the wake lock levels and flags, `validateWakeLockParameters`, `WakeLock`'s reference counting |
| `text/format/DateUtils.java` | `core/java/android/text/format/DateUtils.java` | the whole file; `Calendar` in place of `Time` in `isToday` and `getRelativeTimeSpanString(Context, long, boolean)` |
| `text/method/` `ReplacementTransformationMethod`, `SingleLineTransformationMethod` | the same files in `core/java/android/text/method/` | the whole files |
| `transition/` `AutoTransition`, `TransitionListenerAdapter`, `TransitionValues` | the same files in `core/java/android/transition/` | the whole files |
| `transition/Transition.java` | `core/java/android/transition/Transition.java` | the `(Context, AttributeSet)` constructor, `parseMatchOrder`, `setMatchOrder` with `isValidMatch` and `alreadyContains`, `toString(String)`; no engine |
| `transition/TransitionSet.java` | `core/java/android/transition/TransitionSet.java` | the `(Context, AttributeSet)` constructor, `setOrdering`, the settings passed to the children |
| `transition/` `ChangeBounds`, `Fade`, `Visibility` | the same files in `core/java/android/transition/` | the `(Context, AttributeSet)` constructors, `Visibility.setMode` |
| `util/Range.java`, `util/Size.java` | the same files in `core/java/android/util/` at `android-16.0.0_r4` | the whole files; `Preconditions.checkNotNull` is `Objects.requireNonNull` |
| `util/SizeF.java` | `core/java/android/util/SizeF.java` | the whole file; `Preconditions.checkNotNull` and `checkArgumentFinite` written into it |
| `view/animation/Animation.java` | `core/java/android/view/animation/Animation.java` | the whole file; concrete, no `CloseGuard`; `setStartTime` runs it to its end on the app's main loop |
| `view/animation/RotateAnimation.java` | `core/java/android/view/animation/RotateAnimation.java` | the whole file |
| `widget/AbsListView.java` | `core/java/android/widget/AbsListView.java` at `android-6.0.1_r81` | the whole file; no documentation, accessibility, debug hooks, fast scroller (its setters keep what they are told), edge glow, drawing cache, temporary detach, nested scrolling calls, context menu, saved state, remote adapters, the text filter's input connection and its `typing_filter` layout (the `EditText` is made in Java), mouse and stylus button clicks, `TransitionDrawable.resetTransition` on the selector, scroll profiling or StrictMode spans; scrolling goes through `scrollTo`; private `detachViewsFromParent` and `overScrollVertically`, and its own record of the nested scroll axes it accepted |
| `widget/Gallery.java` | `core/java/android/widget/Gallery.java` at `android-6.0.1_r81` | the whole file; no documentation, accessibility, context menu or the fading of unselected items (a static transformation); a private `detachViewsFromParent` |
| `widget/CheckedTextView.java` | `core/java/android/widget/CheckedTextView.java` | `onCreateDrawableState`, `applyCheckMarkTint` |
| `../com/android/internal/annotations/GuardedBy.java` | `core/java/com/android/internal/annotations/GuardedBy.java` | the whole file |
| `../com/android/internal/graphics/ColorUtils.java` | `core/java/com/android/internal/graphics/ColorUtils.java` at `android-13.0.0_r84` | the whole file |
| `../com/android/internal/graphics/cam/` `CamUtils`, `HctSolver` | the same files in `core/java/com/android/internal/graphics/cam/` at `android-13.0.0_r84` | the whole files |
| `../com/android/internal/util/` `FastXmlSerializer`, `GrowingArrayUtils` | the same files in `core/java/com/android/internal/util/` | the whole files |
| `../com/android/internal/util/XmlUtils.java` | `core/java/com/android/internal/util/XmlUtils.java` at `android-4.4.4_r2` | the whole file |
| `../javax/microedition/khronos/egl/EGLSurface.java` | `opengl/java/javax/microedition/khronos/egl/EGLSurface.java` | the whole file |
| `../javax/microedition/khronos/opengles/` `GL10`, `GL10Ext`, `GL11`, `GL11Ext`, `GL11ExtensionPack` | the same files in `opengl/java/javax/microedition/khronos/opengles/` | the whole files |
| `../../api-impl-jni/util.c` (under `src/`) | `core/jni/android_opengl_GLES20.cpp` | `getPointer` as `get_nio_buffer`; the fields through `jc_*`, the array held inside |
| `../../api-impl-jni/` `android_util_Log.c`, `android_os_SystemClock.c` (under `src/`) | `core/jni/android_util_Log.cpp`; `core/jni/android_os_SystemClock.cpp` and `system/core`'s `libutils/SystemClock.cpp` | in C: Log's three natives; the clocks, Darwin's own on iOS |
| `../../api-impl-jni/os/android_os_Process.c` (under `src/`) | `core/jni/android_util_Process.cpp` at `android-17.0.0_r2` | in C: `getElapsedCpuTime`, `getThreadPriority`, `setThreadPriority`, `readProcLines` |
| `../../api-impl-jni/database/` `android_database_SQLiteCommon.c`, `.h`, `android_database_SQLiteGlobal.c`, `android_database_SQLiteConnection.c` (under `src/`) | the same files in `core/jni/`, `.cpp`, at the tags in their headers; `platform/external/sqlite`'s `android/sqlite3_android.cpp` at `android-17.0.0_r2` | in C: the exceptions of SQLite's errors, every connection native but the blob file descriptor's, the two collations over ICU; `nativeReleaseMemory` without the process-wide configuration |
| `../../api-impl-jni/` `android_opengl_GLES20.c`, `android_opengl_GLES10.c`, `com_google_android_gles_jni_GLImpl.c`, `egl/android_opengl_EGL14.c`, `egl/com_google_android_gles_jni_EGLImpl.c` (under `src/`) | the `.cpp` files of the same names in `core/jni/` at `android-17.0.0_r2` | the natives; some argument checks stricter; the `byte` overloads that are broken in AOSP throw |
| `../../api-impl-jni/` `gl_data.c`, `gl_data.h` (under `src/`) | `core/jni/android_opengl_GLES20.cpp`, `core/jni/com_google_android_gles_jni_GLImpl.cpp` at `android-17.0.0_r2` | the argument checks and the element counts of each `pname` |
| `../../api-impl-jni/content/` `android_content_res_StringBlock.c`, `android_content_res_XmlBlock.c` (under `src/`) | `core/jni/android_util_StringBlock.cpp`, `android_util_XmlBlock.cpp` | in C, every native; strings with their length from the UTF-16 text, a bad document's tree freed |
| `../../libandroid/` `configuration.c`, `sensor.c`, `trace.c` (under `src/`) | the same files in `native/android/`, `.cpp`, at `android-17.0.0_r2`; for the sensors also `frameworks/native`'s `libs/sensor/` `Sensor.cpp`, `SensorManager.cpp`, `SensorEventQueue.cpp` | in C: the functions `libandroid.map.txt` exports, and `AConfiguration_getScreenRound`, `_setScreenRound`; sensors over the shared sensor service, no direct channels; tracing is off |
| `../../libandroid/native_activity.c` (under `src/`) | `native/android/native_activity.cpp` at `android-17.0.0_r2` | the five calls; what they ask for goes to the main thread |
| `../../libandroid/asset_manager.c` (under `src/`) | `native/android/asset_manager.cpp` at `android-17.0.0_r2` | the whole file over libandroidfw's C API |
| `../../libandroid/looper.c` (under `src/`) | `system/core`: `libutils/Looper.cpp` at `android-15.0.0_r36`; `native/android/looper.cpp` | the looper: the wake eventfd, the epoll set keyed by sequence numbers and its rebuild, `pollOnce`, `pollInner` (callbacks outside the lock, removal of a callback that returns 0), `pollAll`, `addFd` (a NULL callback refused unless the looper allows it, the `ENOENT` fallback), `removeFd`, `prepare`; no messages |
| `../com/android/internal/annotations/VisibleForTesting.java` | `platform/frameworks/libs/modules-utils`'s `java/com/android/internal/annotations/VisibleForTesting.java` at `android-17.0.0_r2` | the whole file |
| `../com/android/internal/util/Preconditions.java` | `core/java/com/android/internal/util/Preconditions.java` at `android-11.0.0_r48` | the whole file |
| `../com/android/internal/util/` `FastMath`, `StringPool` | the same files in `core/java/com/android/internal/util/` at `android-17.0.0_r2` | the whole files |
| `annotation/` `ArrayRes`, `CheckResult`, `Hide`, `IdRes`, `LayoutRes`, `WorkerThread` | the same files in `platform/frameworks/libs/modules-utils`'s `java/android/annotation/` at `android-17.0.0_r2` | the whole files |
| `content/` `ComponentCallbacks`, `ComponentCallbacks2`, `DialogInterface` | the same files in `core/java/android/content/` at `android-17.0.0_r2` | the whole files |
| `content/ComponentName.java` | `core/java/android/content/ComponentName.java` at `android-8.1.0_r81` | the whole file |
| `content/pm/VerifierInfo.java` | `core/java/android/content/pm/VerifierInfo.java` at `android-11.0.0_r48` | the whole file |
| `content/pm/FeatureInfo.java` | `core/java/android/content/pm/FeatureInfo.java` at `android-8.1.0_r81` | the whole file |
| `location/GpsStatus.java` | `location/java/android/location/GpsStatus.java` at `android-6.0.1_r81` | the whole file |
| `net/` `ParseException`, `WebAddress` | the same files in `core/java/android/net/` at `android-11.0.0_r48` | the whole files |
| `os/UserHandle.java` | `core/java/android/os/UserHandle.java` at `android-4.4.4_r2` | the whole file |
| `os/RemoteCallbackList.java` | `core/java/android/os/RemoteCallbackList.java` at `android-7.1.2_r39` | the whole file |
| `ravenwood/annotation/RavenwoodKeepWholeClass.java` | `platform/frameworks/libs/modules-utils`'s `java/android/ravenwood/annotation/RavenwoodKeepWholeClass.java` at `android-17.0.0_r2` | the whole file |
| `util/Rational.java` | `core/java/android/util/Rational.java` at `android-11.0.0_r48` | the whole file |
| `util/` `JsonReader`, `MalformedJsonException`, `Property` | the same files in `core/java/android/util/` at `android-17.0.0_r2` | the whole files |
| `database/` `CursorIndexOutOfBoundsException`, `MatrixCursor` | the same files in `core/java/android/database/` at `android-17.0.0_r2` | the whole files |
| `database/CursorWrapper.java` | `core/java/android/database/CursorWrapper.java` at `android-5.1.1_r38` | the whole file |
| `database/` `DatabaseUtils`, `DefaultDatabaseErrorHandler` | the same files in `core/java/android/database/` at `android-8.1.0_r81` | the whole files |
| `database/sqlite/SQLiteQueryBuilder.java` | `core/java/android/database/sqlite/SQLiteQueryBuilder.java` at `android-6.0.1_r81` | the whole file |
| `media/ExifInterface.java` | `media/java/android/media/ExifInterface.java` at `android-8.1.0_r81` | the whole file |
| `opengl/` `EGLContext`, `EGLDisplay`, `EGLSurface` | the same files in `opengl/java/android/opengl/` at `android-17.0.0_r2` | the whole files |
| `../com/android/internal/graphics/cam/` `Cam`, `Frame` | the same files in `core/java/com/android/internal/graphics/cam/` at `android-17.0.0_r2` | the whole files |
| `animation/StateListAnimator.java` | `core/java/android/animation/StateListAnimator.java` at `android-6.0.1_r81` | the whole file |
| `graphics/` `PorterDuff`, `RectF` | the same files in `graphics/java/android/graphics/` at `android-17.0.0_r2` | the whole files |
| `graphics/Rect.java` | `graphics/java/android/graphics/Rect.java` at `android-8.1.0_r81` | the whole file |
| `database/` `AbstractCursor`, `ContentObserver` | the same files in `core/java/android/database/` at `android-17.0.0_r2` | the whole files; no transport of an observer to another process |
| `database/CursorWindow.java` | `core/java/android/database/CursorWindow.java` at `android-17.0.0_r2` | the public API and docs over rows in Java; no parceling |
| `database/sqlite/SQLiteCursor.java` | `core/java/android/database/sqlite/SQLiteCursor.java` at `android-17.0.0_r2` | the whole file; no leak report |
| `database/sqlite/` `SQLiteConnection`, `SQLiteConnectionPool`, `SQLiteDatabase`, `SQLiteOpenHelper` | the same files in `core/java/android/database/sqlite/` at `android-7.1.2_r39`, for `SQLiteOpenHelper` also `android-8.1.0_r81` | the whole files; a sync mode per database, the collators' versions beside the locale, no tracing or event log; the minimum supported version from 8.1 |
| `database/sqlite/` `SQLiteDatabaseConfiguration`, `SQLiteGlobal` | the same files in `core/java/android/database/sqlite/` | the whole files; no lookaside, idle timeout or journal mode; a fixed page size, no system properties |
| `database/sqlite/SQLiteDebug.java` | `core/java/android/database/sqlite/SQLiteDebug.java` at `android-8.1.0_r81` | the whole file; no log of slow queries |
| `provider/` `Contacts`, `OpenableColumns`, `SyncStateContract` | the same files in `core/java/android/provider/` at `android-17.0.0_r2` | the whole files |
| `provider/` `ContactsContract`, `CalendarContract`, `DocumentsContract` | the same files in `core/java/android/provider/` at `android-17.0.0_r2` | the whole files; no entity iterators, alarms or document thumbnails |
| `provider/` `Settings`, `Telephony` | the same files in `core/java/android/provider/` at `android-17.0.0_r2` | the public API; `Settings` answers by itself with the values of `packages/SettingsProvider/res/values/defaults.xml`; no `SmsMessage` |
| `provider/MediaStore.java` | `core/java/android/provider/MediaStore.java`; `ContentResolver.java`'s `loadThumbnail` | names, URIs, thumbnails from the file; only the queries an app makes itself; no insert or scan |
| `opengl/EGLConfig.java` | `opengl/java/android/opengl/EGLConfig.java` at `android-17.0.0_r2` | the whole file |
| `opengl/` `EGL14`, `GLES10` | the same files in `opengl/java/android/opengl/` at `android-17.0.0_r2` | the whole files; no native class initializer |
| `../javax/microedition/khronos/egl/` `EGL10`, `EGLConfig`, `EGLContext`, `EGLDisplay`; `../javax/microedition/khronos/opengles/package-info.java` | the same files in `opengl/java/javax/microedition/khronos/` at `android-17.0.0_r2` | the whole files |
| `../com/google/android/gles_jni/` `EGLConfigImpl`, `EGLContextImpl`, `EGLDisplayImpl`, `EGLSurfaceImpl` | the same files in `opengl/java/com/google/android/gles_jni/` at `android-17.0.0_r2` | the whole files |
| `../com/google/android/gles_jni/EGLImpl.java` | `opengl/java/com/google/android/gles_jni/EGLImpl.java` at `android-17.0.0_r2` | the whole file; no `getInitCount`, no native class initializer |
| `../com/google/android/gles_jni/GLImpl.java` | `opengl/java/com/google/android/gles_jni/GLImpl.java` at `android-17.0.0_r2` | the whole file; no `allowIndirectBuffers`, extension fields or native class initializer |
| `graphics/drawable/` `AnimatedRotateDrawable`, `ClipDrawable`, `InsetDrawable`, `PictureDrawable` | the same files in `graphics/java/android/graphics/drawable/` at `android-17.0.0_r2` | the whole files |
| `graphics/drawable/` `AnimatedVectorDrawable`, `LevelListDrawable`, `TransitionDrawable` | the same files in `graphics/java/android/graphics/drawable/` at `android-6.0.1_r81` | the whole files |
| `graphics/drawable/AnimatedStateListDrawable.java` | `graphics/java/android/graphics/drawable/AnimatedStateListDrawable.java` at `android-17.0.0_r2` | the constant state and its constructor |
| `text/` `BidiFormatter`, `TextWatcher` | the same files in `core/java/android/text/` at `android-17.0.0_r2` | the whole files |
| `text/method/MetaKeyKeyListener.java` | `core/java/android/text/method/MetaKeyKeyListener.java` at `android-17.0.0_r2` | the whole file |
| `text/method/BaseKeyListener.java` | `core/java/android/text/method/BaseKeyListener.java` at `android-5.1.1_r38` | the whole file |
| `text/style/` `ImageSpan`, `ReplacementSpan` | the same files in `core/java/android/text/style/` at `android-17.0.0_r2` | the whole files |
| `text/style/` `AbsoluteSizeSpan`, `LineBackgroundSpan`, `RelativeSizeSpan` | the same files in `core/java/android/text/style/` at `android-8.1.0_r81` | the whole files |
| `view/animation/` `ScaleAnimation`, `TranslateAnimation` | the same files in `core/java/android/view/animation/` at `android-11.0.0_r48` | the whole files |
| `view/animation/AlphaAnimation.java` | `core/java/android/view/animation/AlphaAnimation.java` at `android-17.0.0_r2` | the whole file |
| `view/animation/` `AccelerateDecelerateInterpolator`, `AnticipateInterpolator`, `CycleInterpolator`, `OvershootInterpolator` | the same files in `core/java/android/view/animation/` at `android-4.4.4_r2` | the whole files |
| `view/animation/BaseInterpolator.java` | `core/java/android/view/animation/BaseInterpolator.java` at `android-6.0.1_r81` | the whole file |
| `gesture/` `Gesture`, `GestureConstants`, `GestureOverlayView`, `GesturePoint`, `GestureStore`, `GestureStroke`, `GestureUtils`, `Instance`, `InstanceLearner`, `Learner`, `OrientedBoundingBox`, `Prediction` | the same files in `core/java/android/gesture/` at `android-17.0.0_r2` | the whole files |
| `widget/CheckBox.java` | `core/java/android/widget/CheckBox.java` at `android-11.0.0_r48` | the whole file |
| `widget/ArrayAdapter.java` | `core/java/android/widget/ArrayAdapter.java` at `android-15.0.0_r36` | the whole file |
| `widget/` `Adapter`, `Checkable`, `CursorAdapter`, `CursorFilter`, `HeaderViewListAdapter`, `SimpleAdapter`, `Space`, `WrapperListAdapter` | the same files in `core/java/android/widget/` at `android-17.0.0_r2` | the whole files |
| `widget/RadioGroup.java` | `core/java/android/widget/RadioGroup.java` at `android-7.1.2_r39` | the whole file |
| `view/` `OrientationEventListener`, `OrientationListener` | the same files in `core/java/android/view/` at `android-15.0.0_r36` | the whole files |
| `view/` `SubMenu`, `ViewOutlineProvider` | the same files in `core/java/android/view/` at `android-17.0.0_r2` | the whole files |
| `view/` `DisplayList`, `HardwareCanvas`, `HardwareLayer` | the same files in `core/java/android/view/` at `android-4.4.4_r2` | the whole files |
| `view/TouchDelegate.java` | `core/java/android/view/TouchDelegate.java` at `android-8.1.0_r81` | the whole file |
| `view/autofill/AutofillId.java` | `core/java/android/view/autofill/AutofillId.java` at `android-13.0.0_r84` | the whole file |
| `view/inputmethod/` `CursorAnchorInfo`, `SparseRectFArray` | the same files in `core/java/android/view/inputmethod/` at `android-11.0.0_r48` | the whole files |
| `view/inputmethod/` `CompletionInfo`, `CorrectionInfo` | the same files in `core/java/android/view/inputmethod/` at `android-17.0.0_r2` | the whole files |
| `webkit/URLUtil.java` | `core/java/android/webkit/URLUtil.java` at `android-11.0.0_r48` | the whole file |
| `../../test-runner/android/test/` `AndroidTestCase`, `InstrumentationTestCase`, `InstrumentationTestSuite`, `PerformanceTestCase` | the same files in `test-base/src/android/test/` at `android-17.0.0_r2` | the whole files |
| `../../test-runner/android/test/` `ActivityInstrumentationTestCase`, `ActivityInstrumentationTestCase2`, `ApplicationTestCase`, `MoreAsserts`, `TestCaseUtil` | the same files in `test-runner/src/android/test/` at `android-17.0.0_r2` | the whole files |
| `../../test-runner/android/test/suitebuilder/` `TestGrouping`, `TestMethod`, `TestPredicates`, `TestSuiteBuilder` | the same files in `test-runner/src/android/test/suitebuilder/` at `android-17.0.0_r2` | the whole files |
| `../../test-runner/android/test/suitebuilder/annotation/HasAnnotation.java` | `test-runner/src/android/test/suitebuilder/annotation/HasAnnotation.java` at `android-7.1.2_r39` | the whole file |
| `../../test-runner/com/android/internal/util/Predicates.java` | `core/java/com/android/internal/util/Predicates.java` at `android-7.1.2_r39` | the whole file |
| `graphics/BitmapFactory.java` | `graphics/java/android/graphics/BitmapFactory.java` | the whole file; every source is read into bytes; no density scaling or `outMimeType`, `inPreferredConfig` only sizes `inBitmap` |
| `graphics/{BitmapShader,ComposeShader,LinearGradient,RadialGradient,Shader,SweepGradient}.java` | the same names in `graphics/java/android/graphics/` | the whole files over our natives; sRGB only; the copy of a shader's matrix at `android-8.1.0_r81` |
| `graphics/{BlurMaskFilter,ColorMatrixColorFilter,CornerPathEffect,DashPathEffect,LightingColorFilter,MaskFilter,PathEffect,PorterDuffColorFilter}.java` | the same names | the whole files without natives; `PorterDuffColorFilter.setColor` and `setMode` at `android-8.1.0_r81` |
| `graphics/BlendModeColorFilter.java` | the same name, at `android-17.0.0_r2` | the whole file without natives |
| `graphics/Color.java` | the same name | the whole file; sRGB only |
| `graphics/Matrix.java` | the same name, at `android-17.0.0_r2` | the whole file over our natives |
| `graphics/{Path,Region}.java` | the same names | the whole files over our natives; `Path.op` works on regions |
| `graphics/PorterDuffXfermode.java` | the same name | the whole file; a constructor without a mode |
| `graphics/fonts/FontStyle.java` | the same name, at `android-17.0.0_r2` | the whole file |
| `graphics/Canvas.java` | `graphics/java/android/graphics/{Canvas,BaseCanvas}.java` | argument checks and the blocks marked in the file |
| `graphics/{Paint,Picture}.java` | the same names | the blocks marked in the files |
| `src/shared/android_graphics_Path_curves.c` | `core/jni/android/graphics/Path.cpp` | `approximate` |
| `animation/AnimationHandler.java` | `core/java/android/animation/AnimationHandler.java` at `android-16.0.0_r4` | the whole file; no commit callbacks |
| `animation/Animator.java` | `core/java/android/animation/Animator.java` at `android-17.0.0_r2` | the whole file; adapted to our API |
| `animation/AnimatorInflater.java` | `core/java/android/animation/AnimatorInflater.java` at `android-17.0.0_r2` | the whole file; path values are 6.0.1's `PathParser` types |
| `animation/AnimatorSet.java` | `core/java/android/animation/AnimatorSet.java` at `android-17.0.0_r2` | the whole file; adapted to our API |
| `animation/ObjectAnimator.java` | `core/java/android/animation/ObjectAnimator.java` at `android-17.0.0_r2` | the whole file; adapted to our API |
| `animation/ValueAnimator.java` | `core/java/android/animation/ValueAnimator.java` at `android-17.0.0_r2` | the whole file; no commit of the start time |
| `graphics/drawable/AdaptiveIconDrawable.java` | `graphics/java/android/graphics/drawable/AdaptiveIconDrawable.java` at `android-15.0.0_r36` | the whole file; no `getSourceDrawableResId` |
| `graphics/drawable/AnimationDrawable.java` | `graphics/java/android/graphics/drawable/AnimationDrawable.java` at `android-17.0.0_r2` | the whole file |
| `graphics/drawable/ColorDrawable.java` | `graphics/java/android/graphics/drawable/ColorDrawable.java` at `android-17.0.0_r2` | the whole file; adapted to our API |
| `graphics/drawable/ColorStateListDrawable.java` | `graphics/java/android/graphics/drawable/ColorStateListDrawable.java` at `android-17.0.0_r2` | the whole file; adapted to our API |
| `graphics/drawable/DrawableContainer.java` | `graphics/java/android/graphics/drawable/DrawableContainer.java` at `android-17.0.0_r2` | the whole file; the shown child reaches the toolkit through `native_selectChild` |
| `graphics/drawable/DrawableWrapper.java` | `graphics/java/android/graphics/drawable/DrawableWrapper.java` at `android-17.0.0_r2` | the whole file; adapted to our API |
| `graphics/drawable/GradientDrawable.java` | `graphics/java/android/graphics/drawable/GradientDrawable.java` at `android-15.0.0_r36` | the whole file; a layer only for alpha |
| `graphics/drawable/LayerDrawable.java` | `graphics/java/android/graphics/drawable/LayerDrawable.java` at `android-17.0.0_r2` | the whole file; adapted to our API |
| `graphics/drawable/NinePatchDrawable.java` | `graphics/java/android/graphics/drawable/NinePatchDrawable.java` at `android-8.1.0_r81` | the whole file; drawn by the toolkit; no mirroring |
| `graphics/drawable/RippleDrawable.java` | `graphics/java/android/graphics/drawable/RippleDrawable.java` at `android-11.0.0_r48` | the whole file; the ripple and the hover background are never drawn |
| `graphics/drawable/ShapeDrawable.java` | `graphics/java/android/graphics/drawable/ShapeDrawable.java` at `android-17.0.0_r2` | the whole file; adapted to our API |
| `graphics/drawable/StateListDrawable.java` | `graphics/java/android/graphics/drawable/StateListDrawable.java` at `android-17.0.0_r2` | the whole file; adapted to our API |
| `graphics/drawable/VectorDrawable.java` | `graphics/java/android/graphics/drawable/VectorDrawable.java` at `android-6.0.1_r81` | the whole file; adapted to our API |
| `text/BoringLayout.java` | `core/java/android/text/BoringLayout.java` | the whole file; over our `StaticLayout` |
| `text/Layout.java` | `core/java/android/text/Layout.java` | `getLineForVertical`, `getLineForOffset`, the line end rules and `getParagraphAlignment`; the rest is ours |
| `text/ParcelableSpan.java` | `core/java/android/text/ParcelableSpan.java` at `android-17.0.0_r2` | the whole file; default methods that throw |
| `text/SpannableStringBuilder.java` | `core/java/android/text/SpannableStringBuilder.java` at `android-17.0.0_r2` | the whole file; no `GraphicsOperations` |
| `text/StaticLayout.java` | `core/java/android/text/StaticLayout.java` | the metrics and spacing of a line, which lines get an ellipsis, `LineHeightSpan`; the rest is ours |
| `text/format/DateFormat.java` | `core/java/android/text/format/DateFormat.java` at `android-11.0.0_r48` | the whole file; no calls for another user |
| `text/format/Formatter.java` | `core/java/android/text/format/Formatter.java` at `android-7.1.2_r39` | the whole file; units of 1000 with fixed names; no `formatShortElapsedTime` |
| `text/format/Time.java` | `core/java/android/text/format/Time.java` at `android-8.1.0_r81` | the whole file; zones through `WallTime` |
| `text/method/BaseMovementMethod.java` | `core/java/android/text/method/BaseMovementMethod.java` at `android-17.0.0_r2` | the whole file; adapted to our API |
| `text/method/LinkMovementMethod.java` | `core/java/android/text/method/LinkMovementMethod.java` at `android-8.1.0_r81` | the whole file |
| `text/method/PasswordTransformationMethod.java` | `core/java/android/text/method/PasswordTransformationMethod.java` at `android-13.0.0_r84` | the whole file; hides every character at once |
| `text/method/ScrollingMovementMethod.java` | `core/java/android/text/method/ScrollingMovementMethod.java` at `android-17.0.0_r2` | the whole file; adapted to our API |
| `text/method/TextKeyListener.java` | `core/java/android/text/method/TextKeyListener.java` at `android-13.0.0_r84` | the whole file; adapted to our API |
| `text/style/LeadingMarginSpan.java` | `core/java/android/text/style/LeadingMarginSpan.java` at `android-17.0.0_r2` | the whole file; default methods that throw |
| `text/style/LocaleSpan.java` | `core/java/android/text/style/LocaleSpan.java` at `android-17.0.0_r2` | the whole file; no effect: `Paint` has no locales |
| `text/style/SuggestionSpan.java` | `core/java/android/text/style/SuggestionSpan.java` at `android-17.0.0_r2` | the whole file; adapted to our API |
| `text/style/TextAppearanceSpan.java` | `core/java/android/text/style/TextAppearanceSpan.java` at `android-7.1.2_r39` | the whole file; colors can't be read from a parcel |
| `text/style/TypefaceSpan.java` | `core/java/android/text/style/TypefaceSpan.java` at `android-17.0.0_r2` | the whole file; adapted to our API |
| `text/util/Linkify.java` | `core/java/android/text/util/Linkify.java` at `android-17.0.0_r2` | the whole file; no phone numbers, map addresses or `EventLog` |
| `transition/Slide.java` | `core/java/android/transition/Slide.java` at `android-17.0.0_r2` | the whole file; constructors, edge and XML only |
| `transition/TransitionInflater.java` | `core/java/android/transition/TransitionInflater.java` at `android-17.0.0_r2` | the whole file; tags without a class here are left out; no transition managers |
| `view/animation/AccelerateInterpolator.java` | `core/java/android/view/animation/AccelerateInterpolator.java` at `android-17.0.0_r2` | the whole file; adapted to our API |
| `view/animation/AnimationSet.java` | `core/java/android/view/animation/AnimationSet.java` at `android-11.0.0_r48` | the whole file; adapted to our API |
| `view/animation/AnimationUtils.java` | `core/java/android/view/animation/AnimationUtils.java` at `android-13.0.0_r84` | the whole file; adapted to our API |
| `view/animation/DecelerateInterpolator.java` | `core/java/android/view/animation/DecelerateInterpolator.java` at `android-17.0.0_r2` | the whole file; adapted to our API |
| `view/animation/LinearInterpolator.java` | `core/java/android/view/animation/LinearInterpolator.java` at `android-17.0.0_r2` | the whole file; adapted to our API |
| `view/animation/PathInterpolator.java` | `core/java/android/view/animation/PathInterpolator.java` at `android-7.1.2_r39` | the whole file |
| `graphics/LeakyTypefaceStorage.java` | `graphics/java/android/graphics/LeakyTypefaceStorage.java` at `android-17.0.0_r2` | the whole file; adapted to our API |
| `text/format/TimeFormatter.java` | `core/java/android/text/format/TimeFormatter.java` at `android-8.1.0_r81` | the whole file; zones through `WallTime`; no localized patterns beyond libcore's |
| `text/method/MultiTapKeyListener.java` | `core/java/android/text/method/MultiTapKeyListener.java` at `android-13.0.0_r84` | the whole file |
| `text/method/QwertyKeyListener.java` | `core/java/android/text/method/QwertyKeyListener.java` at `android-13.0.0_r84` | the whole file; no `CharacterPickerDialog` |
| `text/method/Touch.java` | `core/java/android/text/method/Touch.java` at `android-17.0.0_r2` | the whole file; adapted to our API |
| `util/PathParser.java` | `core/java/android/util/PathParser.java` at `android-6.0.1_r81` | the whole file; adapted to our API |
| `util/TimeFormatException.java` | `core/java/android/util/TimeFormatException.java` at `android-8.1.0_r81` | the whole file |
| `view/animation/AnticipateOvershootInterpolator.java` | `core/java/android/view/animation/AnticipateOvershootInterpolator.java` at `android-17.0.0_r2` | the whole file; adapted to our API |
| `view/animation/BounceInterpolator.java` | `core/java/android/view/animation/BounceInterpolator.java` at `android-17.0.0_r2` | the whole file; adapted to our API |
| `animation/PathKeyframes.java` | `core/java/android/animation/PathKeyframes.java` at `android-17.0.0_r2` | the whole file |
| `os/Process.java` | `core/java/android/os/Process.java` at `android-17.0.0_r2` | the whole file; `killProcess` acts on this process only; no process start, pidfd or PCC uids; `getExclusiveCores` is empty |
| `util/` `LongArray`, `AtomicFile`, `TypedValue`, `DisplayMetrics` | the same files in `core/java/android/util/` at `android-17.0.0_r2` | the whole files; no commit events, feature flags or font scale converter; the density is `Display`'s |
| `util/Log.java` | `core/java/android/util/Log.java` | the whole file |
| `../com/android/internal/util/LineBreakBufferedWriter.java` | `core/java/com/android/internal/util/LineBreakBufferedWriter.java` at `android-17.0.0_r2` | the whole file |
| `../../test-runner/android/test/` `ActivityUnitTestCase`, `AndroidTestRunner`, `ClassPathPackageInfoSource`, `InstrumentationTestRunner`, `RenamingDelegatingContext` | the same files in `test-runner/src/android/test/` at `android-17.0.0_r2` | the whole files; the APK paths are kept per class loader |
| `src/shared/activity.c` | `core/java/android/app/ActivityThread.java` | the order of the lifecycle calls |
| `appwidget/AppWidgetProvider.java` | `core/java/android/appwidget/AppWidgetProvider.java` at `android-17.0.0_r2` | the whole file |
| `widget/AbsSpinner.java` | `core/java/android/widget/AbsSpinner.java` at `android-6.0.1_r81` | the whole file; no saved state or accessibility class name |
| `widget/AbsoluteLayout.java` | `core/java/android/widget/AbsoluteLayout.java` at `android-17.0.0_r2` | the whole file; no `debug` |
| `widget/AdapterView.java` | `core/java/android/widget/AdapterView.java` at `android-6.0.1_r81` | the whole file; no accessibility events, saved state or view debug hooks |
| `widget/AutoCompleteTextView.java` | `core/java/android/widget/AutoCompleteTextView.java` at `android-11.0.0_r48` | the whole file |
| `widget/CompoundButton.java` | `core/java/android/widget/CompoundButton.java` at `android-security-10.0.0_r75` | no autofill, saved state or drawing (the toolkit's mark) |
| `widget/CursorTreeAdapter.java` | `core/java/android/widget/CursorTreeAdapter.java` at `android-17.0.0_r2` | the whole file |
| `widget/ExpandableListView.java` | `core/java/android/widget/ExpandableListView.java` at `android-17.0.0_r2` | the whole file; no saved state or accessibility node |
| `widget/FrameLayout.java` | `core/java/android/widget/FrameLayout.java` at `android-17.0.0_r2` | the whole file; no view debug hooks or accessibility class name |
| `widget/GridLayout.java` | `core/java/android/widget/GridLayout.java` at `android-17.0.0_r2` | the whole file; no debug drawing |
| `widget/GridView.java` | `core/java/android/widget/GridView.java` at `android-6.0.1_r81` | the whole file; no accessibility, layout animation parameters or remote adapter |
| `widget/HorizontalScrollView.java` | `core/java/android/widget/HorizontalScrollView.java` at `android-security-10.0.0_r75` | as ScrollView |
| `widget/ImageButton.java` | `core/java/android/widget/ImageButton.java` at `android-security-10.0.0_r75` | no pointer icon |
| `widget/LinearLayout.java` | `core/java/android/widget/LinearLayout.java` at `android-17.0.0_r2` | dividers take their space and aren't drawn |
| `widget/ListPopupWindow.java` | `core/java/android/widget/ListPopupWindow.java` at `android-13.0.0_r84` | the whole file; no drag-to-open |
| `widget/ListView.java` | `core/java/android/widget/ListView.java` at `android-6.0.1_r81` | the whole file; no accessibility or remote adapter; `setCacheColorHint` is AbsListView's |
| `widget/MediaController.java` | `core/java/android/widget/MediaController.java` at `android-security-10.0.0_r75` | the controls are built in code; the panel is a plain FrameLayout, not a PhoneWindow's |
| `widget/MultiAutoCompleteTextView.java` | `core/java/android/widget/MultiAutoCompleteTextView.java` at `android-17.0.0_r2` | the whole file; no accessibility class name |
| `widget/RadioButton.java` | `core/java/android/widget/RadioButton.java` at `android-security-10.0.0_r75` | no autofill or accessibility node |
| `widget/RatingBar.java` | `core/java/android/widget/RatingBar.java` at `android-security-10.0.0_r75` | no stars drawn |
| `widget/RelativeLayout.java` | `core/java/android/widget/RelativeLayout.java` at `android-17.0.0_r2` | the whole file; no accessibility events or view debug hooks |
| `widget/ScrollView.java` | `core/java/android/widget/ScrollView.java` at `android-security-10.0.0_r75` | the rules only; no touch handling, edge effects or computeScroll; `fling` only computes its end, the toolkit scrolls there |
| `widget/Switch.java` | `core/java/android/widget/Switch.java` at `android-security-10.0.0_r75` | no drawing, dragging or animation; keeps drawables, tints and texts for the getters |
| `widget/TabHost.java` | `core/java/android/widget/TabHost.java` at `android-17.0.0_r2` | the whole file; no accessibility; a tab with an Intent shows an empty view |
| `widget/TabWidget.java` | `core/java/android/widget/TabWidget.java` at `android-17.0.0_r2` | the whole file; no accessibility or pointer icon |
| `widget/TableLayout.java` | `core/java/android/widget/TableLayout.java` at `android-17.0.0_r2` | the whole file; no accessibility class name |
| `widget/TableRow.java` | `core/java/android/widget/TableRow.java` at `android-17.0.0_r2` | the whole file; no accessibility class name |
| `widget/TextClock.java` | `core/java/android/widget/TextClock.java` at `android-17.0.0_r2` | the whole file; no clock event delegate and no other user's time |
| `widget/ToggleButton.java` | `core/java/android/widget/ToggleButton.java` at `android-11.0.0_r48` | no indicator layer |
| `widget/Toolbar.java` | `core/java/android/widget/Toolbar.java` at `android-security-10.0.0_r75` | no action menu, expanded action view or popup theme |
| `widget/ViewFlipper.java` | `core/java/android/widget/ViewFlipper.java` at `android-17.0.0_r2` | the whole file; no accessibility class name |
| `widget/ZoomButton.java` | `core/java/android/widget/ZoomButton.java` at `android-17.0.0_r2` | the whole file; no `dispatchUnhandledMove` |
| `content/res/ResourceId.java` | `core/java/android/content/res/ResourceId.java` at `android-17.0.0_r2` | the whole file, unmodified |
| `widget/DropDownListView.java` | `core/java/android/widget/DropDownListView.java` at `android-17.0.0_r2` | the whole file; no hover, touch forwarding or drag-to-open |
| `widget/RtlSpacingHelper.java` | `core/java/android/widget/RtlSpacingHelper.java` at `android-security-10.0.0_r75` | the whole file |
| `../com/android/internal/graphics/drawable/AnimationScaleListDrawable.java` | `core/java/com/android/internal/graphics/drawable/AnimationScaleListDrawable.java` at `android-security-10.0.0_r75` | the whole file; no `updateDensity` |
| `widget/EditText.java` | `core/java/android/widget/TextView.java` at `android-security-10.0.0_r75` | the input attributes, filters in `setText` and the key listener after the app's filters, Enter's rules, `isSuggestionsEnabled`'s variations, the tap that shows the keyboard |
| `widget/EditText.java` | `core/java/android/view/inputmethod/BaseInputConnection.java` | the caret set before `Editable.replace` in `applyEdit` |
| `widget/Spinner.java` | `core/java/android/widget/Spinner.java` at `android-security-10.0.0_r75` | the attributes, the adapter checks, the content's width, `layout` |
| `widget/PopupMenu.java` | `core/java/com/android/internal/view/menu/MenuBuilder.java` at `android-17.0.0_r2` | the order of items, groups, `addIntentOptions`, `performIdentifierAction` |
| `view/AbsSavedState.java` | `core/java/android/view/AbsSavedState.java` at `android-17.0.0_r2` | the whole file |
| `view/Choreographer.java` | `core/java/android/view/Choreographer.java` | the callback queues, frame callbacks and `doFrame`; one per looper thread, its pulse from the app's loop in place of `FrameDisplayEventReceiver`; no FPS divisor or SF instance |
| `view/ContextThemeWrapper.java` | `core/java/android/view/ContextThemeWrapper.java` | the whole file; a wrapper with no theme of its own answers the base's |
| `view/Display.java` | `core/java/android/view/Display.java` | the public API over the toolkit's display metrics; no `DisplayInfo`, layer stack, owner or access check |
| `view/DisplayCutout.java` | `core/java/android/view/DisplayCutout.java` | the whole file; no parceling, proto dump or resource specs |
| `view/GestureDetector.java` | `core/java/android/view/GestureDetector.java` | the whole file; no gesture classification or statistics |
| `view/InputDevice.java` | `core/java/android/view/InputDevice.java` | the constants and the public API over ATL's devices; no parceling, vibrator or pointer type calls |
| `view/KeyCharacterMap.java` | `core/java/android/view/KeyCharacterMap.java` | the public API and its rules; the map is `ATLKeyMap` |
| `view/KeyEvent.java` | `core/java/android/view/KeyEvent.java` | the whole file; the names of the key codes in Java |
| `view/Menu.java` | `core/java/android/view/Menu.java` at `android-17.0.0_r2` | the interface without the shortcut calls and `setGroupEnabled` |
| `view/MenuInflater.java` | `core/java/android/view/MenuInflater.java` | the whole file; no action providers |
| `view/MenuItem.java` | `core/java/android/view/MenuItem.java` at `android-17.0.0_r2` | the interface without shortcuts' getters, `getIntent`, `getMenuInfo`, `collapseActionView` and the action provider |
| `view/MotionEvent.java` | `core/java/android/view/MotionEvent.java` | the whole file; the samples in `ATLMotionState` in place of native code (replaces both rows) |
| `view/PointerIcon.java` | `core/java/android/view/PointerIcon.java` | the types and the bitmap icons; no parceling, system icon loading or large icons |
| `view/ScaleGestureDetector.java` | `core/java/android/view/ScaleGestureDetector.java` | the whole file |
| `view/ViewAnimationUtils.java` | `core/java/android/view/ViewAnimationUtils.java` at `android-17.0.0_r2` | the whole file |
| `view/ViewParent.java` | `core/java/android/view/ViewParent.java` | the interface; without the calls ATL's views don't have |
| `view/ViewPropertyAnimator.java` | `core/java/android/view/ViewPropertyAnimator.java` | the whole file; no hardware layers |
| `view/ViewStub.java` | `core/java/android/view/ViewStub.java` | the whole file |
| `view/ViewTreeObserver.java` | `core/java/android/view/ViewTreeObserver.java` | the whole file; no frame commit callbacks; the toolkit is asked to observe while a listener needs it |
| `view/WindowInsets.java` | `core/java/android/view/WindowInsets.java` at `android-11.0.0_r48` | the whole file; `consumeSystemWindowInsets` and `consumeStableInsets` as at `android-security-10.0.0_r75` |
| `view/WindowInsetsController.java` | `core/java/android/view/WindowInsetsController.java` at `android-11.0.0_r48` | the interface; no `isRequestedVisible` |
| `view/WindowManager.java` | `core/java/android/view/WindowManager.java` | the interface and `LayoutParams`; no parceling, proto dump, color mode or keyboard shortcuts (replaces the old row) |
| `view/accessibility/AccessibilityNodeInfo.java` | `core/java/android/view/accessibility/AccessibilityNodeInfo.java` | the constants and the node's own data; no source, children, window or service connection |
| `view/accessibility/AccessibilityNodeProvider.java` | `core/java/android/view/accessibility/AccessibilityNodeProvider.java` at `android-17.0.0_r2` | the whole file |
| `view/accessibility/CaptioningManager.java` | `core/java/android/view/accessibility/CaptioningManager.java` | the whole file; captioning is off, no settings observer or custom style |
| `view/autofill/AutofillValue.java` | `core/java/android/view/autofill/AutofillValue.java` at `android-17.0.0_r2` | the whole file |
| `view/inputmethod/BaseInputConnection.java` | `core/java/android/view/inputmethod/BaseInputConnection.java` | the whole file |
| `view/inputmethod/EditorInfo.java` | `core/java/android/view/inputmethod/EditorInfo.java` | the whole file, trimmed (replaces the old row) |
| `view/inputmethod/InputMethod.java` | `core/java/android/view/inputmethod/InputMethod.java` | the interface; without most of its abstract methods |
| `view/inputmethod/InputMethodSubtype.java` | `core/java/android/view/inputmethod/InputMethodSubtype.java` | the whole file; no `sort` |
| `view/translation/ViewTranslationCallback.java` | `core/java/android/view/translation/ViewTranslationCallback.java` at `android-17.0.0_r2` | the interface |
| `webkit/CookieManager.java` | `core/java/android/webkit/CookieManager.java` at `android-17.0.0_r2` | the whole file |
| `webkit/ServiceWorkerController.java` | `core/java/android/webkit/ServiceWorkerController.java` at `android-17.0.0_r2` | the whole file |
| `webkit/WebChromeClient.java` | `core/java/android/webkit/WebChromeClient.java` at `android-17.0.0_r2` | the whole file |
| `webkit/WebSettings.java` | `core/java/android/webkit/WebSettings.java` at `android-17.0.0_r2` | the whole file |
| `webkit/WebStorage.java` | `core/java/android/webkit/WebStorage.java` at `android-17.0.0_r2` | the whole file |
| `webkit/WebViewClient.java` | `core/java/android/webkit/WebViewClient.java` at `android-17.0.0_r2` | the whole file |
| `net/http/SslCertificate.java` | `core/java/android/net/http/SslCertificate.java` | the whole file; no certificate view or digests |
| `view/inputmethod/InputContentInfo.java` | `core/java/android/view/inputmethod/InputContentInfo.java` | the whole file; no parceling or URI token |
| `webkit/GeolocationPermissions.java` | `core/java/android/webkit/GeolocationPermissions.java` at `android-17.0.0_r2` | the whole file |
| `webkit/WebSyncManager.java` | `core/java/android/webkit/WebSyncManager.java` at `android-17.0.0_r2` | the whole file |
| `view/` `InputEvent` | the same files in `core/java/android/view/` | the whole files |
| `view/` `WindowInsetsAnimation`, `WindowInsetsAnimationControlListener`, `WindowInsetsAnimationController` | the same files in `core/java/android/view/` at `android-11.0.0_r48` | the whole files |
| `view/inputmethod/` `ExtractedText`, `InputConnection`, `InputConnectionInspector`, `InputConnectionWrapper` | the same files in `core/java/android/view/inputmethod/` | the whole files |
| `webkit/` `ClientCertRequest`, `ConsoleMessage`, `CookieSyncManager`, `HttpAuthHandler`, `JsPromptResult`, `JsResult`, `PermissionRequest`, `RenderProcessGoneDetail`, `SafeBrowsingResponse`, `ServiceWorkerWebSettings`, `SslErrorHandler`, `WebResourceError` | the same files in `core/java/android/webkit/` at `android-17.0.0_r2` | the whole files |
| `net/http/X509TrustManagerExtensions.java` | `core/java/android/net/http/X509TrustManagerExtensions.java` at `android-17.0.0_r2` | the whole file, by method lookup only; no verified chain is a rejection; no user-added roots; no `setNetworkSecurityPolicy` |
| `net/http/` `SslError` | the same files in `core/java/android/net/http/` at `android-17.0.0_r2` | the whole files |
| `util/` `LogPrinter` | the same files in `core/java/android/util/` | the whole files |
| `../com/android/internal/inputmethod/` `SubtypeLocaleUtils` | the same files in `core/java/com/android/internal/inputmethod/` | the whole files |
| `view/Window.java` | `core/java/android/view/Window.java` | the features (`getDefaultFeatures` to `removeFeature`), `adjustLayoutParamsForSubWindow`, `setCloseOnTouchOutside` with `shouldCloseOnTouch`, `Callback` |
| `view/Window.java` | `core/java/com/android/internal/policy/PhoneWindow.java` | `generateLayout` without its frame layouts, as `readTheme` |
| `view/Window.java` | `core/java/com/android/internal/policy/DecorView.java` | `onMeasure`'s least width of a floating window, as `minWidth` |
| `view/Window.java` | `core/java/android/view/View.java`, `core/java/android/view/GestureExclusionTracker.java` | `performCollectViewAttributes`, as `collectSystemUi`; the tracker's update of a view, as `sendExclusion` |
| `view/Window.java` | `core/java/android/view/ViewRootImpl.java` | `performTraversals`' resize mode for an unspecified soft input mode, as `resolveAdjust`; `scrollToRectOrFocus` for the bottom edge, as `wantedPan` |
| `view/Window.java` | `services/core/java/com/android/server/inputmethod/InputMethodManagerService.java` | `startInputOrWindowGainedFocusInternalLocked`'s switch on the soft input state with `doAutoShow`, as `applySoftInputState` |
| `view/ATLInput.java` | `core/java/android/view/ViewRootImpl.java` | touch mode (`enterTouchMode` to `leaveTouchMode`, `checkForLeavingTouchModeAndConsume` with its key sets) and `performFocusNavigation`, as `moveFocus` |
| `view/InsetsController.java` | `core/java/android/view/ViewRootImpl.java`, `core/java/android/view/ViewRootInsetsControllerHost.java` at `android-11.0.0_r48` | `controlInsetsForCompatibility`, `adjustLayoutParamsForCompatibility`, as `setFlags` |
| `view/Surface.java` | `core/java/android/view/Surface.java` | `OutOfResourcesException` |
| `view/TextureView.java` | `core/java/android/view/TextureView.java` | `SurfaceTextureListener` |
| `view/` `ViewOverlay`, `ViewGroupOverlay` | the same files in `core/java/android/view/` at `android-17.0.0_r2` | the public API |
| `view/WindowManagerImpl.java` | `core/java/android/view/WindowManagerGlobal.java` | the checks of `addView`, `updateViewLayout`, `removeView` |
| `view/accessibility/AccessibilityManager.java` | `core/java/android/view/accessibility/AccessibilityManager.java` | the constants and `getRecommendedTimeoutMillis` (replaces the old row) |
| `view/autofill/AutofillManager.java` | `core/java/android/view/autofill/AutofillManager.java` | `AutofillCallback`, `AutofillClient` |
| `view/inputmethod/InputMethodManager.java` | `core/java/android/view/inputmethod/InputMethodManager.java` | the flags and result constants |
| `webkit/WebView.java` | `core/java/android/webkit/WebView.java` at `android-17.0.0_r2` | the `RENDERER_PRIORITY_*` constants and `RendererPriority` |
| `../../backends/ui/gtk/dialog.c` (under `src/`) | `core/java/com/android/internal/widget/ButtonBarLayout.java` | the buttons' order, side by side or stacked |
| `../../backends/ui/gtk/input.c` (under `src/`) | `data/keyboards/Generic.kl` | the key codes by kernel key code, those Android's `KeyEvent` and ATL share |
| `app/ATLActionBar.java` | `core/java/com/android/internal/app/WindowDecorActionBar.java` at `android-17.0.0_r2` | the tab and navigation logic |
| `app/ActivityGroup.java` | `core/java/android/app/ActivityGroup.java` at `android-17.0.0_r2` | the whole file, modified: no child activities, so the group itself is the current one |
| `app/ActivityManager.java` | `core/java/android/app/ActivityManager.java` at `android-17.0.0_r2` | the API and the info classes |
| `app/ActivityOptions.java` | `core/java/android/app/ActivityOptions.java` at `android-17.0.0_r2` | the API |
| `app/AlarmManager.java` | `core/java/android/app/AlarmManager.java` at `android-11.0.0_r48` | the API |
| `app/AlertDialog.java` | `core/java/android/app/AlertDialog.java` at `android-17.0.0_r2` | the whole file, modified: the platform draws the alert, through the ui slot; AlertController.AlertParams and what is needed of AlertController (core/java/com/android/internal/app/AlertController.java) are nested here |
| `app/AppOpsManager.java` | `core/java/android/app/AppOpsManager.java` at `android-17.0.0_r2` | the API |
| `app/ApplicationErrorReport.java` | `core/java/android/app/ApplicationErrorReport.java` at `android-17.0.0_r2` | the whole file, modified: no receiver for reports |
| `app/ApplicationExitInfo.java` | `core/java/android/app/ApplicationExitInfo.java` at `android-17.0.0_r2` | the public constants |
| `app/DatePickerDialog.java` | `core/java/android/app/DatePickerDialog.java` at `android-17.0.0_r2` | the whole file, modified: no validation callback, which our DatePicker lacks |
| `app/Dialog.java` | `core/java/android/app/Dialog.java` at `android-17.0.0_r2` | the whole file, modified: over our Window's atl members in place of WindowManager and PhoneWindow, with an optional native part |
| `app/DownloadManager.java` | `core/java/android/app/DownloadManager.java` at `android-17.0.0_r2` | the API |
| `app/Instrumentation.java` | `core/java/android/app/Instrumentation.java` at `android-17.0.0_r2` | the API and the waits |
| `app/IntentService.java` | `core/java/android/app/IntentService.java` at `android-17.0.0_r2` | the whole file |
| `app/KeyguardManager.java` | `core/java/android/app/KeyguardManager.java` at `android-17.0.0_r2` | the API |
| `app/Notification.java` | `core/java/android/app/Notification.java` at `android-17.0.0_r2` | the constants and the API |
| `app/NotificationChannel.java` | `core/java/android/app/NotificationChannel.java` at `android-security-10.0.0_r75` | the whole file, modified: without the XML, JSON and proto forms |
| `app/NotificationChannelGroup.java` | `core/java/android/app/NotificationChannelGroup.java` at `android-security-10.0.0_r75` | the whole file, modified: without the XML, JSON and proto forms |
| `app/NotificationManager.java` | `core/java/android/app/NotificationManager.java` at `android-security-10.0.0_r75` | the action constants, IMPORTANCE_* and VISIBILITY_NO_OVERRIDE |
| `app/PendingIntent.java` | `core/java/android/app/PendingIntent.java` at `android-17.0.0_r2` | the API |
| `app/Person.java` | `core/java/android/app/Person.java` at `android-17.0.0_r2` | the whole file, modified: a Parcel drops the icon |
| `app/ProgressDialog.java` | `core/java/android/app/ProgressDialog.java` at `android-17.0.0_r2` | the whole file, modified: the platform draws the progress; the secondary progress and the formats are kept, not drawn |
| `app/RemoteInput.java` | `core/java/android/app/RemoteInput.java` at `android-17.0.0_r2` | the whole file, modified: a BadParcelableException where our Parcel throws a checked exception |
| `app/SearchManager.java` | `core/java/android/app/SearchManager.java` at `android-13.0.0_r84` | the API |
| `app/SearchableInfo.java` | `core/java/android/app/SearchableInfo.java` at `android-17.0.0_r2` | the whole file, modified: no context of another user |
| `app/Service.java` | `core/java/android/app/Service.java` at `android-security-10.0.0_r75` | the whole file, modified: no activity manager; startForeground posts through NotificationManager |
| `app/SharedElementCallback.java` | `core/java/android/app/SharedElementCallback.java` at `android-7.1.2_r39` | the whole file |
| `app/SharedPreferencesImpl.java` | `core/java/android/app/SharedPreferencesImpl.java` at `android-17.0.0_r2` | the whole file, modified: loads and writes on the calling thread, apply() without a sync; listeners run on the main looper of the app |
| `app/StatusBarManager.java` | `core/java/android/app/StatusBarManager.java` at `android-17.0.0_r2` | the API |
| `app/TabActivity.java` | `core/java/android/app/TabActivity.java` at `android-17.0.0_r2` | the whole file, modified: the tab host is made here, and the selected tab is not saved |
| `app/TimePickerDialog.java` | `core/java/android/app/TimePickerDialog.java` at `android-17.0.0_r2` | the whole file, modified: no input validation or 24 hour view, which our TimePicker lacks |
| `app/UiModeManager.java` | `core/java/android/app/UiModeManager.java` at `android-security-10.0.0_r75` | the API |
| `app/admin/DevicePolicyManager.java` | `core/java/android/app/admin/DevicePolicyManager.java` at `android-17.0.0_r2` | the API |
| `app/job/JobInfo.java` | `core/java/android/app/job/JobInfo.java` at `android-security-10.0.0_r75` | the whole file, modified: no Parcel form, as Intent and ClipData have none; no lower limit for the backoff; with a copy for JobScheduler |
| `app/job/JobParameters.java` | `core/java/android/app/job/JobParameters.java` at `android-security-10.0.0_r75` | the whole file, modified: it calls the scheduler's job directly, and a Parcel carries that job |
| `app/job/JobScheduler.java` | `core/java/android/app/job/JobScheduler.java` at `android-security-10.0.0_r75` | the API |
| `app/job/JobService.java` | `core/java/android/app/job/JobService.java` at `android-security-10.0.0_r75` | the API |
| `app/job/JobServiceEngine.java` | `core/java/android/app/job/JobServiceEngine.java` at `android-security-10.0.0_r75` | the API |
| `app/job/JobWorkItem.java` | `core/java/android/app/job/JobWorkItem.java` at `android-security-10.0.0_r75` | the whole file, modified: no Parcel form, as Intent has none |
| `app/usage/UsageStatsManager.java` | `core/java/android/app/usage/UsageStatsManager.java` at `android-17.0.0_r2` | the API |
| `os/AsyncTask.java` | `core/java/android/os/AsyncTask.java` at `android-17.0.0_r2` | the whole file, modified: executors, default executor and handler of each app |
| `os/BaseBundle.java` | `core/java/android/os/BaseBundle.java` at `android-11.0.0_r48` | the whole file, modified: its map is always there: no lazy form that keeps a Parcel |
| `os/BatteryManager.java` | `core/java/android/os/BatteryManager.java` at `android-17.0.0_r2` | the whole file, modified: the constants; no battery service |
| `os/Build.java` | `core/java/android/os/Build.java` at `android-17.0.0_r2` | the whole file, modified: one fixed device, whose properties are those of SystemProperties |
| `os/Bundle.java` | `core/java/android/os/Bundle.java` at `android-11.0.0_r48` | the whole file, modified: over BaseBundle's map; the typed getters of 17 |
| `os/DropBoxManager.java` | `core/java/android/os/DropBoxManager.java` at `android-17.0.0_r2` | the whole file, modified: the public API; no drop box service |
| `os/FileObserver.java` | `core/java/android/os/FileObserver.java` at `android-17.0.0_r2` | the whole file, modified: hears no events (:=general-todo::ATL-103=:) |
| `os/Handler.java` | `core/java/android/os/Handler.java` at `android-17.0.0_r2` | the whole file, modified: a new main Handler per call, of the calling thread's app |
| `os/LocaleList.java` | `core/java/android/os/LocaleList.java` at `android-17.0.0_r2` | the whole file, modified: writeString for writeString8 |
| `os/Looper.java` | `core/java/android/os/Looper.java` at `android-13.0.0_r84` | the whole file, modified: the main looper is the app's; loop() returns at the end of a main thread's dispatch; no observer, proto dumps or threshold from a system property |
| `os/Message.java` | `core/java/android/os/Message.java` at `android-13.0.0_r84` | the whole file, modified: no proto dumps; recycle() asks for the target version of the calling thread's app |
| `os/MessageQueue.java` | `core/java/android/os/MessageQueue.java` at `android-13.0.0_r84` | the whole file, modified: next() also returns null where a main thread's dispatch ends; no file descriptor listeners or proto dumps |
| `os/ParcelFileDescriptor.java` | `core/java/android/os/ParcelFileDescriptor.java` at `android-17.0.0_r2` | the whole file, modified: a thread waits for the OnCloseListener; no pipe2, SOCK_CLOEXEC or SOCK_SEQPACKET; mode "w" truncates |
| `os/Parcelable.java` | `core/java/android/os/Parcelable.java` at `android-17.0.0_r2` | the whole file, modified: describeContents and writeToParcel have default bodies |
| `os/PersistableBundle.java` | `core/java/android/os/PersistableBundle.java` at `android-11.0.0_r48` | the whole file, modified: over BaseBundle's map; no XML form |
| `os/ResultReceiver.java` | `core/java/android/os/ResultReceiver.java` at `android-17.0.0_r2` | the whole file |
| `os/ServiceManager.java` | `core/java/android/os/ServiceManager.java` at `android-17.0.0_r2` | the whole file, modified: there is no system process, so no service |
| `os/StatFs.java` | `core/java/android/os/StatFs.java` at `android-17.0.0_r2` | the whole file, modified: /data is the disk of the apps' data |
| `os/StrictMode.java` | `core/java/android/os/StrictMode.java` at `android-17.0.0_r2` | the API |
| `os/SystemProperties.java` | `core/java/android/os/SystemProperties.java` at `android-17.0.0_r2` | the whole file, modified: a fixed set of properties; no handles or change callbacks |
| `os/Trace.java` | `core/java/android/os/Trace.java` at `android-17.0.0_r2` | the whole file, modified: tracing is off, and calls no native |
| `os/TraceNameSupplier.java` | `core/java/android/os/TraceNameSupplier.java` at `android-17.0.0_r2` | the whole file |
| `os/UserManager.java` | `core/java/android/os/UserManager.java` at `android-17.0.0_r2` | the whole file, modified: the public constants and AOSP's answers for a device with one user |
| `os/storage/OnObbStateChangeListener.java` | `core/java/android/os/storage/OnObbStateChangeListener.java` at `android-17.0.0_r2` | the whole file |
| `os/storage/StorageManager.java` | `core/java/android/os/storage/StorageManager.java` at `android-17.0.0_r2` | the API, the constants and convert() |
| `os/storage/StorageVolume.java` | `core/java/android/os/storage/StorageVolume.java` at `android-17.0.0_r2` | the whole file, modified: no dump, and the documents root of the primary volume is "primary", emulated or not |
| `os/strictmode/Violation.java` | `core/java/android/os/strictmode/Violation.java` at `android-17.0.0_r2` | the whole file |
| `transition/TransitionUtils.java` | `core/java/android/transition/TransitionUtils.java` at `android-5.1.1_r38` | the whole file, modified: the root's local matrix is the inverse of its global one |
| `../com/android/internal/os/IResultReceiver.java` | `core/java/com/android/internal/os/IResultReceiver.aidl` at `android-17.0.0_r2` | the generated Stub and Proxy |
| `accounts/IAccountAuthenticator.java` | `core/java/android/accounts/IAccountAuthenticator.aidl` | the whole file; the interface, its descriptor; no transactions |
| `accounts/IAccountAuthenticatorResponse.java` | `core/java/android/accounts/IAccountAuthenticatorResponse.aidl` | the whole file; the interface, its descriptor; no transactions |
| `bluetooth/BluetoothAdapter.java` | `core/java/android/bluetooth/BluetoothAdapter.java` | the whole file; the constants and static methods of a device without an adapter |
| `bluetooth/BluetoothManager.java` | `core/java/android/bluetooth/BluetoothManager.java` | the whole file; no adapter; no members with `BluetoothDevice` |
| `bluetooth/BluetoothProfile.java` | `core/java/android/bluetooth/BluetoothProfile.java` | the whole file; no members with `BluetoothDevice` |
| `bluetooth/le/ScanCallback.java` | `core/java/android/bluetooth/le/ScanCallback.java` | the whole file; no members with `ScanResult` |
| `compat/annotation/UnsupportedAppUsage.java` | `tools/platform-compat: java/android/compat/annotation/UnsupportedAppUsage.java` at `android-13.0.0_r84` | the whole file, unchanged |
| `content/BroadcastReceiver.java` | `core/java/android/content/BroadcastReceiver.java` | the whole file; no pending result of an activity manager: the result methods log; `peekService` answers null |
| `content/ContentCaptureOptions.java` | `core/java/android/content/ContentCaptureOptions.java` | the whole file; without the constructor and helper of the CTS |
| `content/ContextWrapper.java` | `core/java/android/content/ContextWrapper.java` | the public API's signatures and delegation to the base |
| `content/Intent.java` | `core/java/android/content/Intent.java` | the whole file; no proto dumps, shell command parser or cross-process URI preparation; annotations dropped; `EXTRA_TIMEZONE` of `android-11.0.0_r48` |
| `content/IntentSender.java` | `core/java/android/content/IntentSender.java` | the public API over `PendingIntent`; parcels as a local binder |
| `content/LocusId.java` | `core/java/android/content/LocusId.java` | the whole file; an import that only the documentation used dropped |
| `content/RestrictionsManager.java` | `core/java/android/content/RestrictionsManager.java` | the whole file; no service: a device without restrictions |
| `content/SearchRecentSuggestionsProvider.java` | `core/java/android/content/SearchRecentSuggestionsProvider.java` | the whole file, unchanged |
| `content/pm/ActivityInfo.java` | `core/java/android/content/pm/ActivityInfo.java` | the whole file; no document, resize, aspect ratio, VR, color mode or window layout fields |
| `content/pm/ApplicationInfo.java` | `core/java/android/content/pm/ApplicationInfo.java` at `android-4.4.4_r2` | the whole file; the CPU ABIs, the split paths and `minSdkVersion` of later releases added, and parceled |
| `content/pm/ComponentInfo.java` | `core/java/android/content/pm/ComponentInfo.java` | the whole file; no split name, direct boot or banner |
| `content/pm/ConfigurationInfo.java` | `core/java/android/content/pm/ConfigurationInfo.java` at `android-4.4.4_r2` | the whole file; `reqGlEsVersion` starts at 3.0 |
| `content/pm/InstrumentationInfo.java` | `core/java/android/content/pm/InstrumentationInfo.java` at `android-4.4.4_r2` | the whole file; the parcel constructor public |
| `content/pm/LabeledIntent.java` | `core/java/android/content/pm/LabeledIntent.java` | the whole file, unchanged |
| `content/pm/LauncherApps.java` | `core/java/android/content/pm/LauncherApps.java` | the whole file; no service: no profiles, activities or shortcuts |
| `content/pm/ManifestDigest.java` | `core/java/android/content/pm/ManifestDigest.java` at `android-4.4.4_r2` | the whole file; the hex digits made in place |
| `content/pm/PackageInfo.java` | `core/java/android/content/pm/PackageInfo.java` at `android-4.4.4_r2` | the whole file; `splitNames`, `signingInfo` and `getLongVersionCode()` of 10 added |
| `content/pm/PackageInstaller.java` | `core/java/android/content/pm/PackageInstaller.java` | the whole file; over `ATLInstallSession`; package source and user action of `android-13.0.0_r84`, `setRequestUpdateOwnership` of `android-15.0.0_r36` |
| `content/pm/PackageItemInfo.java` | `core/java/android/content/pm/PackageItemInfo.java` at `android-4.4.4_r2` | the whole file; the parcel's fields readable from a subclass; `Parcel.readBundle`'s checked exception |
| `content/pm/PackageManager.java` | `core/java/android/content/pm/PackageManager.java` | the whole file; the public API over `ATLRegistry` and the parsed packages; no hidden calls for other users, moving or sizes |
| `content/pm/PackageParser.java` | `core/java/android/content/pm/PackageParser.java` at `android-4.4.4_r2` | the whole file; one APK; the signer's own certificate; 10's class name rule; no keysets |
| `content/pm/PermissionGroupInfo.java` | `core/java/android/content/pm/PermissionGroupInfo.java` at `android-4.4.4_r2` | the whole file; the parcel constructor public |
| `content/pm/PermissionInfo.java` | `core/java/android/content/pm/PermissionInfo.java` | the whole file; no background permission or request text |
| `content/pm/ResolveInfo.java` | `core/java/android/content/pm/ResolveInfo.java` | the whole file; no auxiliary info, no badged icons |
| `content/pm/ServiceInfo.java` | `core/java/android/content/pm/ServiceInfo.java` at `android-8.1.0_r81` | the whole file; the parcel constructor public; no dump flags |
| `content/pm/ShortcutInfo.java` | `core/java/android/content/pm/ShortcutInfo.java` | the whole file; no service: builders and getters |
| `content/pm/ShortcutManager.java` | `core/java/android/content/pm/ShortcutManager.java` | the whole file; no service: nothing is published; `getShortcuts(int)` and its flags of `android-11.0.0_r48` |
| `content/pm/SigningInfo.java` | `core/java/android/content/pm/SigningInfo.java` | the whole file; the signers alone, no key rotation |
| `location/Address.java` | `location/java/android/location/Address.java` at `android-11.0.0_r48` | the whole file; `Parcel.readBundle`'s checked exception |
| `location/GnssStatus.java` | `location/java/android/location/GnssStatus.java` | the whole file; a constructor for an empty status |
| `net/ConnectivityManager.java` | `core/java/android/net/ConnectivityManager.java` | the whole file; over the device slot, one network; not the `PendingIntent` requests and the rest of :=general-todo::ATL-200=: |
| `net/LocalServerSocket.java` | `core/java/android/net/LocalServerSocket.java` | the whole file; no local sockets: `accept` throws |
| `net/LocalSocket.java` | `core/java/android/net/LocalSocket.java` | the whole file; no local sockets: connecting and binding throw |
| `net/SSLCertificateSocketFactory.java` | `core/java/android/net/SSLCertificateSocketFactory.java` | the whole file; no NPN, channel id, session tickets or Apache factory; `SSLSessionCache` keeps nothing |
| `net/SSLSessionCache.java` | `core/java/android/net/SSLSessionCache.java` | the whole file; keeps nothing |
| `net/TrafficStats.java` | `core/java/android/net/TrafficStats.java` | the whole file; counters `UNSUPPORTED`, tags ignored |
| `net/nsd/NsdManager.java` | `core/java/android/net/nsd/NsdManager.java` | the whole file; no service: finds nothing |
| `net/wifi/WifiInfo.java` | `wifi/java/android/net/wifi/WifiInfo.java` | the whole file; a device that is not on Wi-Fi |
| `net/wifi/WifiManager.java` | `wifi/java/android/net/wifi/WifiManager.java` | the whole file; no Wi-Fi service: off |
| `net/wifi/p2p/WifiP2pManager.java` | `wifi/java/android/net/wifi/p2p/WifiP2pManager.java` | the whole file; no service: `initialize` answers null |
| `nfc/NfcAdapter.java` | `core/java/android/nfc/NfcAdapter.java` | the whole file; the constants; no adapter |
| `nfc/NfcManager.java` | `core/java/android/nfc/NfcManager.java` | the whole file; no adapter |
| `print/PrintManager.java` | `core/java/android/print/PrintManager.java` | the whole file; no service: no jobs |
| `security/keystore/AndroidKeyStoreSpi.java` | `keystore/java/android/security/keystore/AndroidKeyStoreSpi.java` | `setSecretKeyEntry`'s, `load`'s, `store`'s and `setEntry`'s checks; no private keys or certificates |
| `service/notification/StatusBarNotification.java` | `core/java/android/service/notification/StatusBarNotification.java` | the whole file; not parcelable; no context or log helpers |
| `speech/tts/UtteranceProgressListener.java` | `core/java/android/speech/tts/UtteranceProgressListener.java` at `android-11.0.0_r48` | the whole file, unchanged |
| `telecom/ConnectionService.java` | `telecomm/java/android/telecom/ConnectionService.java` | the whole file; no telecom service: `onBind` answers null |
| `telecom/TelecomManager.java` | `telecomm/java/android/telecom/TelecomManager.java` | the whole file; no telecom service |
| `telephony/CellLocation.java` | `telephony/java/android/telephony/CellLocation.java` | the whole file; no phone |
| `telephony/PhoneNumberUtils.java` | `telephony/java/android/telephony/PhoneNumberUtils.java` | the whole file; no carrier configuration; no hidden dial string helpers |
| `telephony/PhoneStateListener.java` | `telephony/java/android/telephony/PhoneStateListener.java` | the whole file; no phone: no callback comes |
| `telephony/SubscriptionManager.java` | `telephony/java/android/telephony/SubscriptionManager.java` | the whole file; no SIM: no subscriptions |
| `telephony/TelephonyManager.java` | `telephony/java/android/telephony/TelephonyManager.java` | the whole file; no phone or SIM |
| `../androidx/annotation/NonNull.java` | `frameworks/support: annotations/src/main/java/androidx/annotation/NonNull.java` at `android-9.0.0_r1` | the whole file, unchanged |
| `../com/android/internal/util/ArrayUtils.java` | `core/java/com/android/internal/util/ArrayUtils.java` | the whole file; with `contains(char[], char)` and `containsAll(char[], char[])` |
| `../com/android/server/am/DumpHeapProvider.java` | `services/core/java/com/android/server/am/DumpHeapProvider.java` | the whole file, unchanged |
| `../org/ccil/cowan/tagsoup/Parser.java` | `external/tagsoup: src/org/ccil/cowan/tagsoup/Parser.java` at `android-17.0.0_r2` | the whole file, unchanged |
| `../org/ccil/cowan/tagsoup/Scanner.java` | `external/tagsoup: src/org/ccil/cowan/tagsoup/Scanner.java` at `android-17.0.0_r2` | the whole file, unchanged |
| `../org/ccil/cowan/tagsoup/Schema.java` | `external/tagsoup: src/org/ccil/cowan/tagsoup/Schema.java` at `android-17.0.0_r2` | the whole file, unchanged |
| `../../shared/android_content_Context.c` (under `src/`) | `core/java/android/content/res/Configuration.java` | `reduceScreenLayout`'s limits |
| `atl/ATLInstallSession.java` | `services/core/java/com/android/server/pm/PackageInstallerSession.java` | the names', the seal's and the progress' rules; the sessions are the process's |
| `content/RestrictionEntry.java` | `core/java/android/content/RestrictionEntry.java` | the whole file, unchanged |
| `content/pm/LauncherActivityInfo.java` | `core/java/android/content/pm/LauncherActivityInfo.java` | the whole file, unchanged |
| `content/pm/VersionedPackage.java` | `core/java/android/content/pm/VersionedPackage.java` | the whole file, unchanged |
| `net/Credentials.java` | `core/java/android/net/Credentials.java` | the whole file, unchanged |
| `net/LocalSocketAddress.java` | `core/java/android/net/LocalSocketAddress.java` | the whole file, unchanged |
| `net/ProxyInfo.java` | `core/java/android/net/ProxyInfo.java` | the whole file; no `isValid` |
| `net/nsd/NsdServiceInfo.java` | `core/java/android/net/nsd/NsdServiceInfo.java` | the whole file, unchanged |
| `net/wifi/SupplicantState.java` | `wifi/java/android/net/wifi/SupplicantState.java` | the whole file, unchanged |
| `telephony/JapanesePhoneNumberFormatter.java` | `telephony/java/android/telephony/JapanesePhoneNumberFormatter.java` | the whole file, unchanged |
| `src/shared/insets.c` | `services/core/java/com/android/server/wm/DisplayContent.java` | `edge_spans`: the exclusion limit used up from the bottom (`addToGlobalAndConsumeLimit`) |
| `src/shared/upcall.c` | `core/java/android/os/MessageQueue.java` | `atl_upcall_looper_message_due`: `next`'s walk past a sync barrier |
| `src/shared/path.c` | `external/skia`: `src/core/SkPath.cpp`, `SkRRect.cpp` | `arc`, `start_segment`, `path_fit_round_rect_radii`, `path_add_draw_arc` |
| `src/shared/matrix.h` | `external/skia`: `src/core/SkMatrix.cpp`, `SkMath.cpp` | `matrix_init_rotate`: the rotation about a point, the snap of a small sine or cosine to 0 |
| `src/shared/bitmap.c` | `external/skia`: `src/opts/SkRasterPipeline_opts.h` | the rounding of RGB_565 and ARGB_4444, and back |
| `src/shared/region.c` | `core/jni/android/graphics/Region.cpp` | `region_scale` |
| `src/shared/android_hardware_SystemSensorManager.c` | `core/jni/android_hardware_SensorManager.cpp` | `nativeGetSensorAtIndex`: the fields it fills |
| `src/shared/media_player_service.h` | `frameworks/av` at `android-16.0.0_r4`: `media/libmedia/include/media/mediaplayer.h`; `system/core` at the same tag: `libutils/binder/include/utils/Errors.h` | the values of the status, state, event and error enums |
| `graphics/RegionIterator.java` | `graphics/java/android/graphics/RegionIterator.java` | the public API and `next` |

`res/framework-res/ids.txt` lists the names of AOSP's resources with their ids, in the format of
`aapt2 link --emit-ids`; that format has no comments, so this is its notice. The build compares the linked
package with it, and `build-aux/framework_res.py --update-ids` writes it anew.

`content/pm/PlatformPermissions.java`'s `TABLE` is this command's output, run in `dine-atl/`:

```sh
curl -s "https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-security-10.0.0_r75/core/res/AndroidManifest.xml?format=TEXT" | base64 -d \
  | python3 -I -c 'import sys, xml.etree.ElementTree as E; a = "{http://schemas.android.com/apk/res/android}"; levels = {"normal": 0, "dangerous": 1, "signature": 2}; perms = sorted((p.get(a + "name"), levels[p.get(a + "protectionLevel", "normal").split("|")[0]]) for p in E.parse(sys.stdin).getroot().iter("permission")); print("\n".join("\t\t\"%s\", %d," % p for p in perms))'
```
