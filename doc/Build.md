<!-- SPDX-License-Identifier: MIT -->
# Building dine-atl

The normal way is the superproject's `tools/dine`, which sets the environment and the options. The second half
of this file is about meson by itself, for work on the build and for another setup. Commands run in the
superproject's root.

## With tools/dine

[`docs/first-run.md`](../../docs/first-run.md) has the packages and the setup of a new PC. Then:

```sh
tools/dine linux build                  # all of it: bionic, art, opensles, atl, atl-headless, atl-headless-one
tools/dine linux build atl              # the gtk build, installed to out/linux/prefix
tools/dine linux build atl-headless     # the headless build, not installed
tools/dine linux build atl-headless-one # the headless build for several apps in one process
tools/dine ios build-atl                # the iOS build, after `ios build-art` and `linux build atl`
```

| Build | Build folder |
|---|---|
| gtk | `out/linux/build/dine-atl` |
| headless | `out/linux/build/dine-atl-headless` |
| headless-one | `out/linux/build/dine-atl-headless-one` |
| iOS | `out/ios/build/dine-atl` |

`tools/dine` sets the gtk folder up once; to change its options after that, use `meson configure` or delete
the folder. The others get their options on every run. The iOS build has the test hooks unless
`DINE_RELEASE=1` is set.

**Never run two builds of one checkout at the same time.** The gtk and headless builds write the JNI headers into the
source tree, `src/api-impl-jni/generated_headers/`, and the other two read them there.

## Dependencies

meson 1.8 or newer, ninja, a C compiler, `pkg-config`, and by build:

| Build | Needs |
|---|---|
| gtk, headless and headless-one | `dine-art`, installed, with its `art-standalone.pc`; `bionic_translation`, installed; a JDK (`javac` and the JNI headers); `d8`; `aapt2`; `zip` and `zipalign`; Python 3.12 or newer; SQLite; ICU |
| gtk | GTK 4.22 or newer, GLib and GIO, graphene, libportal, libgudev, libsecret, libsoup 3, WebKitGTK 6.0, GStreamer's app library, FFmpeg (libavcodec 59.24 or newer), ALSA, speech-dispatcher, GLib's code generators, EGL, GL, Vulkan, OpenXR, libdrm, Wayland with `wayland-scanner`, fontconfig |
| gtk, optional | gtk4-layer-shell: with it the build has the keyboard viewer ([`KeyboardViewer.md`](KeyboardViewer.md)) |
| gtk, for its tests, but needed at each setup | X11, wayland-egl, `dbus-run-session` |
| headless, headless-one | cairo, libpng, libwebp; graphene as a subproject |
| iOS | clang with an iOS SDK, dine-art's iOS build; graphene and stb as subprojects |

The subprojects are git wraps in `subprojects/`: the first setup downloads those that aren't there, which
needs the network.

## Meson by itself

`env.sh` sets what the build needs: `PATH` with a `d8` that works, `JAVA_HOME`, `PKG_CONFIG_PATH` and
`LD_LIBRARY_PATH` for the prefix with ART. It doesn't set `LIBRARY_PATH`, with which the linker finds
`dl_bio`. dine-art and bionic_translation have to be in that prefix already.

```sh
source env.sh
export LIBRARY_PATH="$DINE_LINUX_PREFIX/lib"
meson setup out/linux/build/my-gtk dine-atl --prefix="$DINE_LINUX_PREFIX" --libdir=lib
meson compile -C out/linux/build/my-gtk
```

`meson install -C out/linux/build/my-gtk` replaces the gtk build in that prefix. ATL has to be installed into
the prefix that has ART: the program looks for ART there, and for its own jars next to ART's.

The headless build is the same with one backend named for each slot:

```sh
meson setup out/linux/build/my-headless dine-atl --prefix="$DINE_LINUX_PREFIX" --libdir=lib \
  -Dhost=cli -Dloop=poll -Dui=headless -Dgfx=record -Ddevice=none -Dsystem=none -Dshell=none -Dmedia=none
meson compile -C out/linux/build/my-headless
```

For several apps in one process add `-Dprocess_mode=one-process -Djni_calls_dir=$PWD/out/linux/build/my-headless`.
That build compiles no Java. To run it from its folder, link the headless build's jars and
`res/framework-res/framework-res.apk` into the same places there.

`meson test -C <build folder>` runs the C tests; `tools/dine test native` runs the same ones and compares the
result with the expected one.

The iOS build is a cross build, and its cross file is made by the superproject's
`tools/libexec/build-ios-atl.sh`. It compiles no Java: it takes the jars, `jni_calls.h` and `jni_calls.c` from
an installed gtk build.

## Options

| Option | Values, the default first | Chooses |
|---|---|---|
| `host` | `gtk`, `cli`, `embedded` | what starts the VM and the apps |
| `process_mode` | `auto`, `per-process`, `one-process` | whether a process runs one app or several. Each `host` supports one or both: `gtk` per-process today (:=general-todo::ATL-479=: adds one-process), `cli` both, `embedded` one-process. `auto` is the first of them; meson stops at one that the host doesn't have |
| `loop` | `glib`, `poll`, `cfrunloop` | the event loop of the Android main thread |
| `ui` | `gtk`, `headless`, `uikit` | windows, view nodes, input |
| `gfx` | `gsk`, `record`, `coregraphics` | drawing, bitmaps, text |
| `device` | `desktop-linux`, `ios`, `none` | sensors, vibrator, network state, location |
| `system` | `desktop-linux`, `ios`, `none` | clipboard, key store, wallpaper, push |
| `shell` | `desktop-linux`, `ios`, `none` | opening links and files, sharing, the file picker |
| `media` | `desktop-linux`, `ios`, `none` | sound, players, codecs |
| `test_hooks` | `true`, `false` | the hooks that the test suites use (`Envs.md`, "Test hooks") |
| `jni_calls_dir` | empty; a folder | where another build's `jni_calls.h` and `jni_calls.c` are: this one then compiles no Java. Cross builds need it |

The defaults are the gtk build. The backends aren't free to mix: meson stops at a combination that doesn't
work. Only the sets that `tools/dine` uses are built and tested.

## Outputs

In the build folder, and with `meson install` under the prefix:

| File | Installed in | Is |
|---|---|---|
| `android-translation-layer` | `bin/` | the program. Don't install the headless one over it: the name is the same |
| `api-impl.jar` | `lib/java/dex/android_translation_layer/` | the framework |
| `gstub.jar`, `ghax.jar` | the same | the stand-ins for Google's packages |
| `test_runner.jar` | the same | `android.test`; not built by default: `meson compile -C <build folder> test_runner.jar` |
| `framework-res.apk` | the same | the framework's resources |
| `libtranslation_layer_main.so` | its `natives/` | the natives |
| `libandroid.so.0` | `lib/` | the NDK's functions for apps' libraries (gtk) |
| `jni_calls.h`, `jni_calls.c` | `include/atl/` | the wrappers through which C calls Java |
| `fonts.xml` | `share/atl/system/etc/` | the font list that apps read |

The iOS build makes one static library, `libtranslation_layer_main.a`, and installs it with the headers of the
embedded host.

## Running from the build folder

A build runs without an installation when `RUN_FROM_BUILDDIR` is set and the working directory is the build
folder. Paths on the command line then have to be absolute:

```sh
source env.sh
APK=$PWD/third_party/apks/demo_app.apk
export DINE_PREFIX=$PWD/out/linux/appdata RUN_FROM_BUILDDIR=1
cd out/linux/build/dine-atl
./android-translation-layer "$APK" -X -Xint
```

ART and `bionic_translation` still come from the prefix. So does `libandroid.so.0`, if the gtk build is
installed there: after a change in `src/libandroid`, install the build, or put the build folder first with
`LD_LIBRARY_PATH=$PWD:$LD_LIBRARY_PATH`.

## Traps

| Message or symptom | Cause |
|---|---|
| `Dependency "art-standalone" not found` | `PKG_CONFIG_PATH` lacks the prefix with ART: `source env.sh`; or dine-art isn't built |
| `library 'dl_bio' not found` | `LIBRARY_PATH` lacks `$DINE_LINUX_PREFIX/lib` |
| `gfx=gsk goes with ui=gtk and only with it`, and others like it | only some of the slot options are set |
| `d8` stops with a Java version error | the build runs on JDK 8, and the system's `d8` needs a newer one. The superproject's `tools/bin/d8` picks that; `env.sh` puts it first in `PATH` |
| the build stops because the framework's resources and `ids.txt` differ | a resource is new or gone, or a public id changed: `QuickHelp.md`, "A framework resource" |
| the build stops at a line of `jni_calls.list` | that member doesn't exist in the Java classes |
| `git status` shows changed `generated_headers/` | a native method changed. The headers are tracked: they belong to the change |
| the iOS build doesn't know a new native or a new class | it uses the installed gtk build's files: run `tools/dine linux build atl` first |
