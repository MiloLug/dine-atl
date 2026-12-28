<!-- SPDX-License-Identifier: MIT -->
# Environment variables

What dine-atl's code reads. "Set" means that the variable exists, with any value, also an empty one: to turn
such a switch off, unset it. The builds are gtk, headless and iOS (`README.md`). In Dine on the phone nobody
has a shell: the app sets the variables itself. These are always `DINE_PREFIX`, `ANDROID_ROOT` (its resource
folder), `ANDROID_DATA`, `XDG_CACHE_HOME`, `ANDROID_LOG_TAGS` and `ANDROID_PRINTF_LOG`, so the log filter
there is Dine's. Its dev builds can set others for a test.

## Files and start

| Variable | Values | Effect | Builds |
|---|---|---|---|
| `DINE_PREFIX` | a folder, absolute or relative to the working directory; empty counts as unset | where installed packages (`apps/`, `registry.sqlite`), their data (`data/`) and the reports of the apps that failed (`reports/`, the newest 20) are; made when missing. Unset: `$HOME/.dine` | all |
| `HOME` | a folder | only for the default of `DINE_PREFIX`; with neither, ATL stops with an error | all |
| `RUN_FROM_BUILDDIR` | set | the jars, `framework-res.apk` and the native library come from the working directory, which has to be the build folder, not from the installation | gtk, headless, headless-one |
| `ATL_SKIP_NATIVES_EXTRACTION` | set | the libraries in the APK's `lib/` aren't unpacked into the app's data at the start; those already there are used | gtk |
| `BIONIC_LD_LIBRARY_PATH` | folders, separated by `:` | where the app's native libraries are searched, after the app's data folder | gtk |
| `FLATPAK_ID` | set, by Flatpak | `--install` writes no D-Bus service file | gtk |

## What the app sees

| Variable | Values | Effect | Builds |
|---|---|---|---|
| `ATL_IS_AUTOMOTIVE` | set | `PackageManager` has the feature of a car | all |
| `ATL_IS_TELEVISION` | set | `PackageManager` has the features of a TV and of its launcher | all |
| `ATL_IS_WATCH` | set | `PackageManager` has the feature of a watch, and `Configuration.isScreenRound()` is true | all |
| `ATL_GHAX` | `1` or `true`: on; empty or unset: on; anything else: off | `ghax.jar`, stand-ins for classes of Google's libraries, comes before the app's own classes | all |
| `ATL_VALIDATE_CERTS` | set | reading an APK's signature checks every file in it, not the manifest alone: a file without a signature, or with another one, makes it fail | all |
| `ANDROID_ROOT` | a folder | `Environment.getRootDirectory()`; unset: `/system`, which never applies in Dine. ART and androidfw read it too | all |
| `DOWNLOAD_CACHE` | a folder | `Environment.getDownloadCacheDirectory()`; unset: `/cache` | all |
| `ANDROID_OBJECT_FILTER` | `<class pattern>@<property>=<pattern>`, with more `@<property>=<pattern>` if wanted | which objects `DebugUtils.isObjectSelected` accepts, as on Android: the class has to match, and one of the properties | all |

## Desktop

| Variable | Values | Effect | Builds |
|---|---|---|---|
| `ATL_DISABLE_WINDOW_DECORATIONS` | `0` or `false`: off; anything else: on | on: the window has no title bar; off: it has one. Unset: it has one when the desktop's button layout has a close, minimize or maximize button | gtk |
| `ATL_FORCE_FULLSCREEN` | set | the window starts in fullscreen | gtk |
| `ATL_CRASH_WINDOW` | `0` or `false`: off; anything else: on | on, also when unset: a window that tells of a crash, with the report's text, opens once the process of the app that crashed has ended. Read at the start: the app can't change it | gtk |
| `ATL_DIRECT_EGL` | set | EGL draws into a native surface under the window, not into textures that GTK shows | gtk |
| `ATL_UGLY_ENABLE_LOCATION` | set | the desktop's answer to an app that wants the location is yes. Unset: no | gtk |
| `ATL_UGLY_ENABLE_MICROPHONE` | set | the same for the microphone | gtk |
| `ATL_UGLY_ENABLE_WEBVIEW` | set | a `WebView` is a WebKitGTK view. Unset: an empty view | gtk |

An app that was installed with `--install` starts from the desktop with the values that these had at the
install: `ATL_CRASH_WINDOW`, `ATL_DISABLE_WINDOW_DECORATIONS`, `ATL_FORCE_FULLSCREEN`, `ATL_IS_AUTOMOTIVE`, `ATL_IS_TELEVISION`,
`ATL_IS_WATCH`, the three `ATL_UGLY_ENABLE_*`, `DINE_PREFIX` (as an absolute path), `LD_LIBRARY_PATH` and
`RUN_FROM_BUILDDIR` (with the working directory). They are written into its desktop entry and its D-Bus
service file.

## Debugging

| Variable | Values | Effect | Builds |
|---|---|---|---|
| `JDWP_LISTEN` | a port | the VM waits at its start for a Java debugger on that port | gtk, headless, headless-one |

## Test hooks

Only builds with the meson option `test_hooks` read these; it is on by default. The test suites and
`tools/dine dbg` set them.

| Variable | Values | Effect | Builds |
|---|---|---|---|
| `ATL_DIALOG_ANSWERS` | labels, separated by `;`; `!cancel` cancels | answers the alerts and menus of each app in order: a button, a list row or a menu item with that label. An alert or menu without a matching answer ends the process with exit code 1. Empty counts as unset | gtk, headless |
| `ATL_HOLD_START` | `prepare`, `bound`, `join`, `looper`, `application` or `activity` | the first app's start waits there, before the step for `prepare` and `join` and after it for the others, until the app's end is recorded, and prints `atl: start held at <step>` | several apps in one process |
| `ATL_FAIL` | `<n> throw` or `<n> stop` | the n-th Java method or constructor that C calls on the app's main thread, from the start on, throws or has the app end in it; 0 prints the calls instead; which calls count: `src/shared/test_fail.h` | headless-one |
| `ATL_DUMP_VIEWTREE` | set | prints the view tree at the window's first layout, and lines when dialogs and drawables are freed; headless and iOS also when views are | all |
| `ATL_DUMP_DISPLAYLIST` | set | prints a view's display list after each of its draws | headless, iOS |
| `ATL_DBG_AGENT` | a path for a socket | starts the agent through which `tools/dine dbg` and the tests read and drive the UI, and lets any process of the user attach a debugger. The crash window's process has its own at that path with `.crash-window` at its end | gtk |
| `ATL_DBG_ATTACH` | set | lets any process of the user attach a debugger | headless |
| `ATL_WATCH_LIMITS` | `<input ms>,<start ms>` | after how long an app that doesn't answer an input, or doesn't finish its start, counts as hung | several apps in one process |
| `ATL_WATCH_LOG` | set | prints an app's longest start and longest answer to an input so far, each time one is longer | several apps in one process |
| `ATL_TEST_MEDIA_SINK` | `realtime` | sound goes to a silent output that runs at the real speed | all |
| `ATL_TEST_PLAYER_STALL_MS` | milliseconds | how long a player may wait for data before it fails | iOS |
| `ATL_TEST_PLAYER_PAUSES_MS` | milliseconds | pauses a player by itself, that long after its start | iOS |
| `ATL_TEST_EXTRACTOR_INTERRUPTS` | a number n | refuses every nth read of a media file; 0: none | iOS |
| `ATL_TEST_EXTRACTOR_TRIES` | a number | how often a refused read is tried | iOS |

The variables of the tests themselves start with `DINE_TEST_`. The tests' APKs read them, and so does Dine's
dev code: it reads `DINE_TEST_SCENARIO` and sets `DINE_TEST_FIXTURES`.

## Set by ATL

- `LC_ALL` becomes `C.UTF-8` in the gtk and headless builds, whatever it was.
- `GNOTIFICATION_BACKEND` becomes `freedesktop` in the gtk build at the first notification, unless it is set
  or the app has a desktop entry.

`TMPDIR` is in the source of `MemoryFile` for systems other than Linux, which no build compiles today.

## Read by the libraries

ART, androidfw and liblog in dine-art, bionic_translation, GTK, GStreamer and others read variables of their
own. `XDG_DATA_DIRS` tells bionic_translation where its table of library names is (`Architecture.md`, "An
app's native libraries"). Two of liblog are useful with ATL: `ANDROID_LOG_TAGS` and `ANDROID_PRINTF_LOG`
(`QuickHelp.md`, "Reading the log").
