<!-- SPDX-License-Identifier: MIT -->
# Architecture

How an APK's code runs on dine-atl, from the start of the process down to the host's toolkit. The design rules
behind it are in the superproject's [`notes/atl-port.md`](../../notes/atl-port.md).

```
the app: its dex code, resources and, on gtk, its .so files
        |
android.* in Java            src/api-impl/      one implementation for every build
        |  JNI
shared natives               src/shared/, a part of src/api-impl-jni/
        |  C calls down      src/slots/*.h      ^ upcalls: src/shared/upcall.h
backends                     src/backends/<slot>/<name>/
        |
GTK, UIKit, or records for tests; the OS
```

Everything runs in one process, in one VM: ART with libcore, from `dine-art`. There is no system server. What
Android does in other processes, such as the package manager, the clipboard service or window management, is
Java or C code in the app's own process here, or the host's service.

## The source

| Folder | Has |
|---|---|
| `src/api-impl/` | the framework in Java: `android.*`, some `androidx`, `com`, `javax` and `org` classes. Classes named `android.atl.ATL…` are the layer's own |
| `src/api-impl-jni/` | JNI helpers (`util.h`, `defines.h`), portable natives (resources, SQLite, log, message queue), and natives only the gtk build has |
| `src/shared/` | natives and services that every build shares; they call the slots |
| `src/slots/` | the C interface of each slot |
| `src/backends/` | the implementations of the slots |
| `src/jni_calls/` | the list of Java members that C calls, from which the build makes typed wrappers |
| `src/libandroid/` | the NDK's libraries for apps' native code; gtk build only |
| `src/main-executable/` | the gtk build's program |
| `src/gstub/`, `src/ghax/` | stand-ins for Google's packages: code of Google's preinstalled packages, and classes that replace those an app brings |
| `src/test-runner/` | `android.test` classes for apps started with `--instrument` |
| `res/` | the framework's resources, and `fonts.xml` |
| `protocol/` | Wayland protocols for the on-screen keyboard; gtk build only |

## Hosts

The host is what starts the VM and the apps. It is a slot like the others (`src/slots/host.h`), and also holds
the entry point:

| Host | Entry | Process modes |
|---|---|---|
| `gtk` | `src/main-executable/main.c`, a `GtkApplication` | per-process today (:=general-todo::ATL-479=: adds one-process) |
| `cli` | `src/backends/host/cli/main.c`, for the headless builds | per-process, one-process |
| `embedded` | `src/backends/host/embedded/atl_embedded.h`, a C API; the app that embeds ATL owns the VM. On iOS this is Dine | one-process |

The process mode is chosen when ATL is built (the meson option `process_mode`): one app per process, or several
in one VM. C reads `ATL_ONE_PROCESS`, 0 or 1. Java asks `ATLLoadedAppManager.isOneProcess()`, since all builds share one
`api-impl.jar`.

Every host goes through the same steps, which are in `src/shared/startup.c`:

1. **Prefix.** Open the folder with the installed packages, `$DINE_PREFIX`.
2. **VM.** Create it with `api-impl.jar` and `framework-res.apk` on the class path, and load ATL's native
   library, `translation_layer_main`. The embedded host leaves the creation to the app around it, which may start
   apps before the VM is there: their threads wait for it.
3. **Package.** `android.atl.ATLInstaller` finds the package in the prefix's registry (`registry.sqlite`). An
   APK given by path is installed first unless the registry has it. The result is an `ATLLoadedApp`: one app
   in the VM, with its class loader, resources, managers and thread group. Its C half is `struct atl_app`
   (`src/shared/app.h`).
4. **App.** On the thread that becomes the app's Android main thread: prepare the main `Looper`, make the
   `Application`, then the content providers, call `Application.onCreate`, then create and start the first
   activity, or the instrumentation.

State of an app belongs to its `ATLLoadedApp`, never to a static field, since in the one-process mode the VM runs several apps.
Another package whose code or resources the app uses (`createPackageContext`, a service of that package) gets an
`ATLLoadedApp` of its own in each app that uses it (`ATLLoadedApp.other`), as each Android process has its own `LoadedApk`:
its classes, statics and `Application` are not those of the package's own run.
Every thread an app starts is in the app's thread group, and ART hands C the app of the calling thread
(`atl_app_current`).

## Java

`src/api-impl` is one jar for all builds. Most of it is AOSP's code, unmodified or with small changes;
[`licensing/AOSP.md`](../licensing/AOSP.md) lists the fork's own ports; AOSP files that came with upstream carry AOSP's header. Code of our own
stands where AOSP's would talk to a system service.

An app's class loader has the framework's as its parent, so a framework class always wins over a class of that
name in the APK. The app's own path starts with `ghax.jar`, whose classes replace Google's in the APK, then
come the APK and its splits.

The device that apps see is Android 10, API level 29 (`android.os.SystemProperties`).

## Natives

A Java `native` method is a C function named `Java_<class>_<method>`. The gtk and headless builds link them
into `libtranslation_layer_main.so`; on iOS they are in a static library inside the app, where ART looks them
up by the same names.

- Natives in `src/shared/` and the portable ones in `src/api-impl-jni/` are in every build. Most turn Java's
  arguments into C types and call a slot; those for resources, SQLite and the log call their library.
- The others in `src/api-impl-jni/`, among them GL, EGL, `WebView` and notifications, work on GTK directly and
  are in the gtk build only. In another build a call to one throws `UnsatisfiedLinkError`.

C calls Java only through the generated `jc_*` functions (`QuickHelp.md`, "calling Java from C").

## Slots and backends

A slot is a C interface to one part of the host. Each build has exactly one backend per slot, chosen by a
meson option and bound by the linker.

| Slot | Covers | gtk | headless | iOS |
|---|---|---|---|---|
| `host` | the process, the task, the screen's state | `gtk` | `cli` | `embedded` |
| `loop` | the Android main thread's event loop, loops of worker threads | `glib` | `poll` | `cfrunloop` |
| `ui` | windows, dialogs, menus, toasts, a node per view, input, text fields | `gtk` | `headless` | `uikit` |
| `gfx` | canvas, paint, bitmaps, drawables, text | `gsk` | `record` | `coregraphics` |
| `device` | sensors, vibrator, network state, location, access to them | `desktop-linux` | `none` | `ios` |
| `media` | sound output and input, players, codecs, speech, volume | `desktop-linux` | `none` | `ios` |
| `system` | clipboard, key store, wallpaper, push messages | `desktop-linux` | `none` | `ios` |
| `shell` | opening links and files, sharing, picking files, MIME types | `desktop-linux` | `none` | `ios` |

- Shared code calls down with C types only. Backends contain no JNI, except the hosts and parts of the gtk
  one.
- Backends call up through `src/shared/upcall.h`: measure, layout and draw a view, a dialog's result, a
  sensor's event. A backend holds a Java object as an opaque `struct atl_ref`.
- A `none` backend gives the answer of a device without the feature and prints a line the first time each call
  comes.
- `src/backends/ui/records/` is the part that headless and uikit share: a tree of records for views, with
  layout, hit tests and drawing in C. `src/backends/gfx/cairo/` draws into bitmaps on gtk and headless.
- `src/shared/*_service.c` stand between natives and a slot where several apps share one device: they keep
  what each app owns and drop it when the app ends.
- With the meson option `test_hooks`, `src/shared/*_hooks.c` can stand in for a backend: test sensors, a test
  clipboard, a sound output without a device.

## A view

Every `android.view.View` has a node of the `ui` slot, made in its constructor. Java owns the state; the node
is what the toolkit shows. A `TextView`, a `Button`, a `ProgressBar`, an `ImageView`, a `ScrollView` and an
`EditText` have nodes of their own kinds, which the toolkit draws. So has a `HorizontalScrollView`. On the gtk
build `SeekBar`, `Spinner`, `DatePicker`, `TimePicker`, `SurfaceView` and `WebView` are GTK widgets too, made
past the slot. In the other builds making one of these six throws `UnsatisfiedLinkError`; Java has no
fallback. The rest is Java: layouts, lists and an app's own views.

For a layout pass the backend asks Java to measure and lay out (`atl_upcall_view_measure`,
`atl_upcall_view_layout`), and Java sets each node's frame with `ui_view_layout`. For a view whose class
draws, the backend calls `atl_upcall_view_draw` with a canvas of the `gfx` slot: a `GtkSnapshot` on gtk, a
display list elsewhere, which UIKit's layers replay on iOS.

## Threads and the loop

An app has one Android main thread, which runs its `Looper` and all calls to the `ui` slot:

| Build | The Android main thread |
|---|---|
| gtk | the process's main thread, which also runs GTK |
| headless | a thread per app with an 8 MiB stack |
| iOS | a thread per app with its own `CFRunLoop`, never UIKit's main thread |

The platform's loop is in charge. When a message is due, the `loop` backend calls `Looper.loop()` once
(`atl_upcall_looper_loop`), and it returns when no message is due any more. It also returns early when the
platform has other work, so that layout, frames and input get their turn between messages. Other threads reach
the main thread with a Java message or with `loop_main_post`.

On iOS the backend collects UIKit's changes on the Android main thread and sends them to UIKit's thread once
per layout or draw pass. The Android thread may wait for UIKit's; UIKit's never waits for an Android one.

Events of the `device` slot reach Java on a delivery thread (`src/shared/device_delivery.h`). An app that uses devices has its
own, in its thread group: its jobs take locks of the app, so one that hangs holds up that app alone. One more serves no app.

With several apps in one process a native thread that never attaches to the VM watches for an app on screen that
doesn't answer (`src/shared/watchdog.h`), and an app ends in one place, `src/shared/app_end.h`
([`QuickHelp.md`](QuickHelp.md), "calling Java from C").

## Resources

`framework-res.apk` holds the framework's own resources, themes and manifest, made from `res/framework-res`.
An app's `AssetManager` has the APK first, then that package. Parsing and lookup are AOSP's `androidfw` in
dine-art, which C reaches through `androidfw_c_api.h`.

## Files

| In the prefix | Has |
|---|---|
| `registry.sqlite` | the installed packages; every process on the prefix shares it |
| `apps/<package>/` | the package's APKs |
| `data/<package>/` | the app's data folder, which is also its "external storage" |

## An app's native libraries

Only the gtk build runs an app's `.so` files. At the start it unpacks those for the machine's ABI from the APK
into `lib/` of the app's data. They are linked against bionic, Android's C library, so ART loads them with the
linker of `bionic_translation`, which gives them its own `libc.so` on top of the host's, and other libraries
by a table of names. It reads the table from `bionic_translation/cfg.d` in each folder of `XDG_DATA_DIRS`
(unset: `/usr/local/share:/usr/share`), and always from `/etc/bionic_translation/cfg.d`. Without the table a
name is looked up among the host's libraries. The build installs the table in the prefix's `share`, which
`env.sh` doesn't add to the variable, so set it for the run:

```sh
XDG_DATA_DIRS="$DINE_LINUX_PREFIX/share:/usr/local/share:/usr/share" android-translation-layer <apk>
```

`src/libandroid` is what such code gets for `libandroid.so`: `ANativeWindow`, `ALooper`, `AInputQueue`,
`AAssetManager`, `ASensorManager`, `AConfiguration` and more. The `AMediaCodec` functions are there for
linking only: no codec can be made. It also has the functions named `bionic_…`, which that linker prefers to
those without the prefix. With them EGL, Vulkan and OpenXR work on a window that is a GTK widget: by default
an app's frame becomes a texture that GTK shows. `libOpenSLES.so` is `libopensles-standalone`.

A few absolute paths of Android are replaced when native code opens them
(`src/main-executable/libc_bio_path_overrides.c`): the font list, `/system/fonts/` and `/storage/emulated/0/`.
