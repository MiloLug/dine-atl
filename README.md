<!-- SPDX-License-Identifier: MIT -->
# dine-atl

Runs Android apps without Android: a layer between an APK and the system it runs on. It has the `android.*`
framework in Java, the native code under it, and backends that take windows, drawing, sound and the rest to
the host. The app's bytecode runs on ART, Android's runtime, which comes from the sibling fork `dine-art`.

dine-atl is a part of the dine superproject, whose goal is to run Android apps on an iPhone. It is checked out
there as the submodule `dine-atl/`, and built and tested from there with `tools/dine`. If you found this repo
alone, get the superproject first: nothing here sets up ART and the other libraries that ATL needs. Links that
start with `../` lead into the superproject:

- [`../README.md`](../README.md): layout, all commands, the debug server.
- [`../docs/first-run.md`](../docs/first-run.md): packages and setup on a new PC.
- [`../notes/atl-port.md`](../notes/atl-port.md): the design of the port and its stages.
- [`../notes/bug-tracker.md`](../notes/bug-tracker.md),
  [`../notes/general-todo.md`](../notes/general-todo.md): what is broken or missing.

The code started as a fork of
[android_translation_layer](https://gitlab.com/android_translation_layer/android_translation_layer) (ATL), a
layer for Linux desktops on GTK. In the fork, toolkit and OS code sits behind exchangeable backends, and there
are two more builds, headless and iOS. Upstream isn't merged any more:
[`../notes/decisions.md`](../notes/decisions.md) says how its changes are taken.

## Builds

| Build | For | Command | Build folder in the superproject |
|---|---|---|---|
| gtk | a Linux desktop: apps in GTK 4 windows | `tools/dine linux build atl` | `out/linux/build/dine-atl`, installed to `out/linux/prefix` |
| headless | tests: no display, no toolkit | `tools/dine linux build atl-headless` | `out/linux/build/dine-atl-headless`, not installed |
| iOS | a static library that the app Dine links | `tools/dine ios build-atl` | `out/ios/build/dine-atl`, installed to `out/ios` |

Run the commands in the superproject's root. `tools/dine linux build` without a stage also builds what ATL
needs (`bionic_translation`, `dine-art`, `libopensles-standalone`). The iOS build takes the jars and the JNI
headers of the gtk build, so that one comes first. Never run two builds at once.
[`doc/Build.md`](doc/Build.md) has the dependencies, the options and how to use meson by itself.

## Run

The gtk build, from the superproject's root:

```sh
source env.sh
DINE_PREFIX=$PWD/out/linux/appdata android-translation-layer third_party/apks/demo_app.apk -X -Xint
```

`DINE_PREFIX` is the folder for installed packages and their data. `-X` hands an option to the VM; `-Xint`
turns its JIT off, as on the iPhone. `android-translation-layer --help` lists the options. `docs/first-run.md`
says where the APK comes from.

## Test

From the superproject's root, after both Linux builds:

```sh
tools/dine test native         # the build's own C tests
tools/dine test framework      # android.* APIs, JUnit in the VM
tools/dine test interpreter    # test APKs as scenarios
tools/dine test package        # install, query, removal
tools/dine test apps           # real APKs up to their log markers
tools/dine test unit           # the harness, the build scripts, rules for the C code
```

One app of `apps`, `forecastie`, fetches a weather report, so it fails without a network. The suites run on
the headless build; `native`, `framework`, `interpreter` and `apps` take `--gtk` for the gtk one. The suites
`native`, `framework`, `interpreter` and `package` live here, each with a README in its folder under `tests/`.
[`../tests/README.md`](../tests/README.md) describes every suite, those on the phone too.

## Documentation

| File | Has |
|---|---|
| [`doc/Architecture.md`](doc/Architecture.md) | how an app's code runs, and which part of the source does what |
| [`doc/Build.md`](doc/Build.md) | dependencies, options, outputs, traps |
| [`doc/QuickHelp.md`](doc/QuickHelp.md) | adding a class, a native or a slot call; tests, code style, reading the log |
| [`doc/Envs.md`](doc/Envs.md) | environment variables |
| [`doc/DBusIntentApi.md`](doc/DBusIntentApi.md) | intents between apps on a Linux desktop |
| [`doc/AOSP.md`](doc/AOSP.md) | this fork's ports from AOSP, each with its origin |
| [`doc/GooglePlayLibraries.md`](doc/GooglePlayLibraries.md) | the stand-ins for classes of Google Play's app libraries |
| [`doc/HtcClasses.md`](doc/HtcClasses.md) | the stand-ins for two classes of HTC phones |
| [`doc/KeyboardViewer.md`](doc/KeyboardViewer.md) | showing an app's on-screen keyboard with the gtk build |

## License

Code that Lia Va wrote for this fork, or that was written for it in clean rooms, is under the MIT license
(`LICENSE-MIT.txt`), Lia Va's edits inside files under another license included. A file that is wholly ours says so in
its first lines: `SPDX-License-Identifier: MIT`.

Upstream ATL is under the GNU GPL version 3 (`LICENSE.txt`). Its own code was rewritten or replaced by AOSP's, and the
history keeps it. `LICENSE.txt` still holds for the fork as a whole. What was replaced, and which lines still equal
upstream's, is in Dine's `notes/GPL-purge/README.md`. Nobody with legal training has reviewed it.

Code by others keeps the license its header or folder states:

- AOSP code: the Apache License 2.0 (`LICENSE-APACHE-2.0.txt`, `NOTICE-AOSP.txt`); the fork's own
  ports are listed in `doc/AOSP.md`;
- parts of Skia, in the files that `doc/AOSP.md` names: the BSD 3-Clause License (`LICENSE-SKIA.txt`);
- TagSoup (`src/api-impl/org/ccil/cowan/tagsoup/`): the Apache License 2.0;
- the Wayland protocol XML in `protocol/`: the notice in each file.
