<!-- SPDX-License-Identifier: MIT -->
# Native tests

An ATL build's own meson tests, each a C program built with the build: `tools/dine test native` on
the headless build, `--gtk` on the gtk one (after `tools/dine linux build`; engine
`tests/harness/native.py`). The iOS cross build has none.

- `loop`: the loop slot's rules on the build's backend alone, poll on headless and glib on gtk (a
  scheduled dispatch, a wake before a schedule, posts across threads and after a quit, a dispatch
  that yields to a post); source `tests/loop/loop_test.c`.
- `queue`, `queue-one`: `MessageQueue`'s native poll on a fake loop slot, built for one app in the process and for
  several: what it answers when the thread's app ends before the wait and in it; source `tests/loop/queue_test.c`.
- `pointers`: the pointer tracker gtk and uikit share (ids, action codes, a table that stays right
  when a gesture ends during a delivery); source `tests/loop/pointers_test.c`.
- `device-none`: the device slot's `none` backend, every answer (each access granted, a request's
  one upcall before it returns, no location provider, the location switch on) and each call's line
  printed once; source `tests/device/none_test.c`.
- `device-delivery`: the device slot's delivery threads on a fake VM, one per app and one of no app (their
  attach in the app's thread group, runs in signal order, coalesced signals, frees, a job that hangs, an app's
  end, a refused attach); source `tests/device/delivery_test.c`.
- `app-end`, `app-end-one`: the end of an app (`src/shared/app_end.c`) on a fake VM, built for one app in the
  process and for several: who ends it and with what status, the order of its threads, services, report and loop,
  failures at once, texts that never come, no memory for a thread, the failures of no app and their counting;
  source `tests/shared/app_end_test.c`.
- `device-hooks`: the device slot's test hooks in front of a fake backend (test sensors after the
  machine's, the test network, the test vibrator and its log, the test host's access per kind: a
  request at once unless undetermined in the foreground, waiting ones ended by an answer, the
  background or a clear, its requests counted; test location providers after the machine's, their
  starts and stops logged, scripted fixes kept as their last, the test location switch; a location
  access set or clear signalling the location service); source
  `tests/device/hooks_test.c`.
- `device-access`: the shared host access service on a fake backend (one host request per kind
  that every wait meanwhile shares, each wait done once, oldest first, an answer inside the request,
  an app's end releasing its waits, a wait made after it released at once); source
  `tests/device/access_test.c`.
- `device-desktop-access` (gtk): the `desktop-linux` host access: location and the microphone each by its
  own environment variable, motion granted, a request's one upcall, of its kind; source
  `tests/device/desktop_access_test.c`.
- `device-connectivity`: the shared connectivity service (each watch signalled at every network
  change; an app's end releasing its own watches once, with no signal after; a watch made after its
  app's end released at once); source `tests/device/connectivity_test.c`.
- `device-sensors`: the shared sensor service on a fake backend (one stream per sensor at the
  shortest period of every app's queues, clamped to the sensor's delays; restarts and stops; one
  signal until a take; event order across sensors and flushes; a burst kept whole; a full queue
  dropping its oldest over all its sensors; a disabled sensor's waiting events; a failed post; app
  end and free); source `tests/device/sensors_test.c`.
- `gfx-gsk-ninepatch` (gtk): a nine-patch gives GSK the same slice textures at every size, each with its
  own texels, until the bitmap's pixels change; source `tests/gfx/ninepatch_test.c`.
- `libandroid-trace`: every `ATrace_*` function callable, tracing off; source
  `tests/libandroid/trace_test.c`.
- `libandroid-looper` (gtk): the NDK looper on the glib main loop (an fd added to the main
  thread's `ALooper` firing its callback with `ALOOPER_EVENT_INPUT`, a callback returning 0 removed,
  `ALooper_removeFd`, a NULL callback refused with -1 and the process going on, a worker idling
  exactly while it polls); source `tests/libandroid/looper_test.c`.
- `libandroid-egl` (gtk): the pixels of a `SurfaceView` that GL draws into, read back from the texture
  the widget shows (GLES 2 and 1, a config without alpha, an sRGB surface, a context without a config,
  an app framebuffer), the app's GL state and errors across a swap, the pacing of swaps, a surface
  destroyed with a frame under way, an app that draws on the main thread, `eglGetError`, pbuffers,
  `eglTerminate`; source `tests/libandroid/egl_test.c`.
- `libandroid-native-window` (gtk): `ANativeWindow_fromSurface` on a thread that the main thread waits for,
  for a widget with a size; the size it follows afterwards, also one that changed before the main loop turned;
  a widget that gets its size later, on both threads; a `Surface` without a widget; source
  `tests/libandroid/native_window_test.c`.
- `libandroid-input` (gtk): `AInputQueue` on a real window with made GDK events: touches, moves joined into one event,
  keys, the queue on an app's `ALooper`; source `tests/libandroid/input_test.c`.
- `libandroid-configuration`: `AConfiguration_*` over libandroidfw (each field set and read alone,
  language and country as two letters without a NUL, diff, match, isBetterThan, the configuration of an
  `AssetManager`); source `tests/libandroid/configuration_test.c`.
- `libandroid-sensor`: the NDK's sensor functions over the shared sensor service and a fake backend
  (which sensors are listed, names and types, refused arguments, the queue's descriptor in an
  `ALooper` and readable exactly while events wait, rates, an event's fields, disabling, one-shot
  sensors, an app's end, events from another thread); source `tests/libandroid/sensor_test.c`.
- `device-location`: the shared location service on a fake backend of two providers, as AOSP's
  LocationManagerService (each provider at the smallest interval of every app's requests, a
  replacement keeping it running; passive and fused requests; the first fix, minimum time with its
  jitter and minimum distance; a single request's provider stopped at its take; one signal until a
  take; the change flag; incomplete fixes dropped; a failed post; app end and free; a fix sent
  inside a start; withheld requests as AOSP's app op: no provider run, no fix, their last fix still
  advanced, changes still signalled, a pending fix dropped at withholding); source
  `tests/device/location_test.c`.
- `device-vibrator`: the shared vibrator service on a fake vibrator, as AOSP's VibratorService
  (one-shots and waveforms as its VibrateThread plays them, timed from each device call's return,
  an on longer than the slot takes as pieces, the last vibration winning but for its two rules, prebaked effects and their fallbacks,
  cancel by token, app end); source `tests/device/vibrator_test.c`.
- `device-desktop-vibrator`, gtk only: the `desktop-linux` vibrator on a fake udev and event node (the
  device with rumble taken, a periodic wave where there is none, the gain once, an effect's length and its
  one place, stops before the next and at an off);
  source `tests/device/desktop_vibrator_test.c`.
- `device-iio`, gtk only: the `desktop-linux` backend's IIO accelerometer on a fake sysfs tree in
  the build dir (the first complete device by name; its name, scale and range; values negated and
  turned by the mount matrix; the timer's period and stop; a device without a matrix or name, with
  offsets, under a locale with a decimal comma; a sample that can't be read left out); source
  `tests/device/iio_test.c`.
- `ninepatch`: `ninepatch_slices` (the share of stretched sections, shared edges, empty and
  transparent sections, an axis without a stretched one, too little room, divs out of order or
  outside the bitmap); source `tests/shared/ninepatch_test.c`.
- `path`: the lines a curve is flattened into, for an oval of cubics and one of quads (its area, every
  point on the curve), and what `path_contains` and `region_set_path` answer just inside and just outside;
  source `tests/shared/path_test.c`.
- `device-portal`, gtk only: the `desktop-linux` location backend on a fake location portal on a
  private bus (one session, at EXACT while gps runs, its interval in seconds, a change while a start
  is in flight; fixes to the running providers, their time and unknown values; NotAllowed at
  CreateSession or Start turning the switch off, not asked again until a stop or another session);
  source `tests/device/portal_test.c`.
- `system-none`: the system slot's `none` backend (a write moves the count and returns it, the
  kinds and item read back, a clear; the keystore's put over an alias, the same alias in two
  packages, aliases, delete, a clear of one package; no wallpaper, no push), each call's line
  printed once; source `tests/system/none_test.c`.
- `system-hooks`: the system slot's test hooks in front of a fake backend (the machine's clipboard
  first; a take, a test write and another app's copy each moving the count up and calling the
  upcall; the item Dine wrote; a release back to the machine's clipboard, past every count before;
  the test wallpaper, allowed, keeping a copy of each PNG while the machine's rests); source
  `tests/system/hooks_test.c`.
- `system-clipboard`: a change goes once to each app that watches, and to none that ended; source
  `tests/system/clipboard_test.c`.
- `system-push`: a package's messages to the app that exported it last, none after its end, and an export after the app's
  end changing nothing; source `tests/system/push_test.c`.
- `shell-none`: the shell slot's `none` backend, every answer and each call's line printed once,
  each pick cancelled in its call; source `tests/shell/none_test.c`.
- `shell-hooks`: the shell slot's test hooks in front of a fake backend (scripted schemes, files and
  shares, the calls logged and kept from the machine, each logged value's newlines and backslashes
  escaped, the log's overflow; picks waiting for their answer, oldest first, cancelled when the test
  shell goes; its tokens given back to it, the machine's to the machine); source
  `tests/shell/hooks_test.c`.
- `failure`: every failure code's title and message and every button's label in English and Spanish; the log
  line and the report under AddressSanitizer: its lines, texts that are missing, broken UTF-8, control characters,
  long names, messages and stack traces, the newest 20 kept also with a clock set back, reports of several threads
  at once, a full disk and a prefix that can't be written; source `tests/shared/failure_test.c`.
- `shell-fd-path`: `atl_fd_path` (a regular file's path; none for a pipe, a directory, a deleted
  file or a name that now belongs to another file); source `tests/shell/fd_path_test.c`.
- `shell-picked-files`: the picked files' grants (ids from the clock, only the app a grant went to
  finds it with its path and modes, none after the app ends, which gives back their tokens) and
  picks (an answer posted to the asking app once; a second answer, one to nothing asked, one whose
  app ended or whose post failed gives back its tokens); source `tests/shell/picked_files_test.c`.

- `ui-color-scheme` (gtk): GTK's light or dark look by the shown theme's text colour, and the app's night by the
  desktop's setting alone, on a fake settings portal on a private bus; source `tests/ui/color_scheme_test.c`.
- `ui-crash-window` (gtk): the crash window's texts by the environment's language, the report's text shown and
  copied, also one with broken UTF-8, and why one can't be read; the process it is started in: its arguments, the
  environment from the app's start, its wait for the app's end, no descriptor of the app but the one it waits on, also when the app has none
  left, and a start that fails; source `tests/ui/crash_window_test.c`.
- `ui-redraw` (gtk): a redraw asked for by a GTK widget under views that draw through Java, each child drawn once,
  also when the parent draws its children one by one or leaves one out; source `tests/ui/redraw_test.c`.
- `ui-records`: headless's and iOS's window records when a NULL view comes from a thread whose app has ended, and after a
  close, also one inside a layout pass: no hook of the backend is called; source `tests/ui/records_test.c`.
- `ui-title-bar` (gtk): the title bar's text colour for the app's status bar colour over its window
  background: the light flag for an opaque colour, else by what is seen, else the theme's; source
  `tests/ui/title_bar_test.c`.

- `media-none`: the media slot's `none` backend (a silent output that plays at its rate on the
  monotonic clock, holds while paused and after a stop's play-out, drops on a flush; no
  microphone; a player fails inside its open; sounds loaded with their upcall inside the load, voices ended at once; no speech; no
  codec; no file taken apart; AOSP's default music volume) and each call's line printed once; source `tests/media/none_test.c`.
- `media-hooks`: the media slot's test hooks in front of a fake backend (the machine's output until
  a take, then the test sink's stepped streams: a stop's play-out, pause, flush, a starved
  stream's lost steps, a wait a step ends; each stream on the side it opened on; a release back to
  the machine, or to the real-time sink `ATL_TEST_MEDIA_SINK=realtime` started; the rendered
  count; the sink's players: prepared or failed inside the open, each end told once, a real-time
  one's by itself; the sink's speech: silent, ended when told, each owner's apart); source `tests/media/hooks_test.c`.
- `media-focus`: the host's interruptions on their way to the focus stack, on a fake loop (events in
  order, a delivery to each joined app's loop, a doubled start and a stray end dropped, only the net
  change kept while no app joined, none to an ended app); source `tests/media/focus_test.c`.
- `media-player-service`: the shared player service on a fake backend whose events the test sends
  (every call in every state against mediaplayer.cpp; a prepare in both forms, ended by its source, a
  failure, a reset, a release or the app's end; queued seeks; an end that crosses a seek, a
  setLooping or a stop; the next player; gain, duck and speed; events racing calls), no call on a
  closed player, none overlapping and none under the service's lock; source
  `tests/media/player_service_test.c`.
- `media-service`: the shared media service on a fake backend that plays stepped frames and logs
  what it is written (AudioTrack.cpp's blocking write: it waits only while started, and a pause, a
  stop, a release or the app's end returns it; writers taking turns; a static track's feeder,
  its loops, place and stop; gain and duck; flush; recorders; sounds and voices; an app's end
  racing a blocked writer), no call on a closed stream and none overlapping on one stream; source
  `tests/media/service_test.c`.
- `media-speech`: the shared speech service on a fake backend and loop: one client's flush and stop
  leave another's utterances, QUEUE_DESTROY drops the app's, start, done, stop and error reach the
  app's looper in order, blank texts and silences end by themselves, a backend that died is opened
  again, an app's end closes its speech and frees every object, waiting at most its bound for a
  backend that hangs; source `tests/media/speech_test.c`.
- `media-voices`: the voice mixer gtk and the phone share, on sounds of known samples (left and right
  gain, rate, a file's own rate, loops with no gap, the last frame, pause and resume, voices summed,
  mono and surround, 128 voices, a sound unloaded under a voice, the 1 MB cap's numbers, failed
  loads); source `tests/media/voices_test.c`.
- `asset-input-stream` (gtk): the GIO stream over an APK's asset on a fake asset: reads from its place to the
  end, a read error, the one delete at a close or with the last reference; source
  `tests/shared/asset_input_stream_test.c`.
- `media-codec-data` (gtk): the join of a video's csd-0 and csd-1 under AddressSanitizer, each of its own
  size; source `tests/media/codec_data_test.c`.
- `media-mpris` (gtk): MediaSession's MPRIS player on a private bus (the properties for each state and action, the
  place as it plays, a track's texts and id, which callback each method reaches, a method without its action);
  source `tests/media/mpris_test.c`.
- `media-desktop-codec` (gtk): the `desktop-linux` audio decoders on the packets of a 440 Hz tone: every
  frame of AAC, HE-AAC, MP3, Opus and FLAC, times, a packet's frames in parts, a full decoder, a broken
  packet, flush and drain, AAC with ADTS headers; source `tests/media/desktop_codec_test.c`.
- `media-desktop-extractor` (gtk): the `desktop-linux` extractor under AddressSanitizer, on a clip with sync
  pictures at 0, 0.4 and 0.8 s and a tone: formats and codec data, samples with times, flags and start
  codes, every seek mode, the same in Matroska, MPEG-TS and fragmented MP4; MP3, ADTS, Ogg Opus, FLAC,
  Vorbis, PCM as 16-bit, HEVC's units; ALAC, which has no track but its tags; an edit list, a variable
  frame rate; what a seek in a long file reads; junk, a playlist, a cut and a deleted file; a file's
  tags, cover, type and size for MediaMetadataRetriever. FFmpeg's muxers make the further files; source `tests/media/desktop_extractor_test.c`.
- `media-desktop-player` (gtk): the `desktop-linux` player on a fake output stream, silent: m4a, mp3,
  ogg, wav and a video's sound to their last frame, the place after each kind of seek, loops with no
  gap, speed, pauses, files that fail, a clip without sound, a machine with no output device or one
  that opens slowly, a prepared player at rest; http, its user agent and cookies, HLS, a server that
  hangs, is slow, knows no ranges, gives them unannounced or breaks off, all
  on 127.0.0.1 (`ffmpeg` makes the clips and the HLS files); source
  `tests/media/desktop_player_test.c`.
- `media-desktop-sound` (gtk): the `desktop-linux` sounds on a fake output stream, silent:
  GStreamer's decode of a wav and an ogg to the last frame, the 1 MB cap, refused files, one stream
  for every voice that closes once idle, voices that end on time with no device; source
  `tests/media/desktop_sound_test.c`.
- `media-desktop-speech` (gtk): the `desktop-linux` speech against a fake speech-dispatcher on a
  loopback port, silent: a daemon that never answers, one without a voice, the voices without
  their variants, what a message sets first, a stop's late events, a daemon that leaves; source
  `tests/media/desktop_speech_test.c`.

A row is a meson test (`meson.build`'s `test(...)`), graded on meson's result.
`expectations/linux-x86_64-{headless,gtk}.json`: rows expected to fail; `.tests.txt` beside each:
the rows a whole run executes (the superproject's `tests/harness/README.md` "Baselines").
