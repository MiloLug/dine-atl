<!-- SPDX-License-Identifier: MIT -->
# Changing dine-atl

How to do the common changes, with the rules the code follows. `Architecture.md` explains the parts. Commands
run in the superproject's root unless the text says otherwise.

## AOSP first

A class or a native comes from AOSP where that works. It is written by hand only where Android's code would
need Android's services: the activity manager, the window manager, the media server. A port may come from any
release, also one newer than the API level that ATL reports.

- A copied file keeps AOSP's header, which also names the AOSP file and its tag, and says whether it is
  modified.
- A file with ported parts starts with a "Portions Copyright" notice for them.
- Each port gets a row in [`licensing/AOSP.md`](../licensing/AOSP.md), whose first paragraphs have the exact rules and the command
  that fetches a file at a tag.

## A new framework class

1. Put the file into `src/api-impl`, in the folder of its package. The build compiles the whole folder; there
   is no list to edit.
2. Port it, or write it. A public method that can't work here does what Android documents for a device without
   the feature.
3. Keep state that belongs to an app in the app's own objects (`android.atl.ATLLoadedApp` leads to them), not
   in static fields: the headless-one and iOS builds run several apps in one VM.
4. Build with `tools/dine linux build atl`.

Stand-ins for Google's code don't go there. A class that replaces one in the APK goes into `src/ghax`, code of
a package that is preinstalled on phones into `src/gstub`. Five older stand-ins are in `src/api-impl` all the
same: [`GooglePlayLibraries.md`](GooglePlayLibraries.md).

## A framework resource

`res/framework-res/` has AOSP's resource folders, the manifest and `ids.txt`. The build makes
`framework-res.apk`, `android.R`, `android.Manifest` and `com.android.internal.R` from it with `aapt2`. None
of these is tracked, and nobody edits them.

1. Change or add the resource under `res/framework-res/res/`. A public one has its id in a `<public>` line in
   `res/framework-res/res/values/`. A private one that our Java code names needs a `java-symbol` line in
   `symbols.xml` there; without it `com.android.internal.R` has no field for it.
2. Build. `ids.txt` lists every resource with its id, and the build stops when the package and the list
   differ: a new resource, a removed one, a changed public id. The message names the lines and prints the
   command that writes the list anew (`build-aux/framework_res.py --update-ids`).
3. Read the change of `ids.txt` before you keep it. The id of a resource that stays must never change:
   compiled apps and layouts hold the numbers.

## A new native

`src/shared/android_widget_ProgressBar.c` is a short example of the whole way.

1. Declare the method `native` in Java. The build writes its C prototype to
   `src/api-impl-jni/generated_headers/<class>.h`, with `_` for each `.` of the class name. These headers are
   tracked by git: a change of a native changes its header too.
2. Write the function in `src/shared/<class>.c`, and include the generated header there: then the compiler
   checks the signature. A new file goes into `shared_sources` in `meson.build`.
3. Turn the arguments into C types and call a slot. `src/api-impl-jni/defines.h` has the macros: `_INTPTR`
   makes a `jlong` of a pointer, `_PTR` turns it back, `_REF` and `_WEAK_REF` make global references.
4. Build the gtk build, the headless one, then iOS. iOS takes the headers from the source tree, and the jars
   and `jni_calls` from the installed gtk build.

A native that is no use without GTK can stay in `src/api-impl-jni/`, in the gtk build's sources. In the other
builds Java then gets an `UnsatisfiedLinkError`.

## A slot call

1. Declare the function in `src/slots/<slot>.h`, with C types only: no JNI, no GTK, no UIKit. Its comment says
   what the signature can't: who frees, which thread calls.
2. Implement it in each backend of that slot under `src/backends/<slot>/`, `none` included. Only the linker
   notices a missing one, and each build links one backend per slot, so all three have to be built. The iOS
   build is a static library and links nothing: there it shows only when Dine is linked, in
   `tools/dine ios run`.
3. An event that goes up to Java gets a function in `src/shared/upcall.h`. The backend calls that, not Java.

The rules for slots are in the superproject's [`notes/atl-port.md`](../../notes/atl-port.md), "Interface
rules".

## calling Java from C

C code calls Java through typed wrappers, never through `FindClass` or `GetMethodID`. To call a method, read
a field or make an object that no C code uses yet:

1. Add it to `src/jni_calls/jni_calls.list`, under its class:
```
android.view.View
  performClick
  field widget
```
   `new` is a constructor. Parameter types are only needed to pick one of several overloads
   (`remove(int) as removeAt`); `as` gives the C name.
2. Include `"jni_calls.h"` and call the wrapper:
```C
jlong widget = jc_get_View_widget(env, this);
jc_View_performClick(env, this);
jobject array = (*env)->NewObjectArray(env, 2, jc_class(env, JC_CLASS_String), NULL);
```

The build generates `jni_calls.h` from the list and the class files (`build-aux/jni_calls.py`), so a misspelt
member stops it with the line of the list, and a wrong number of arguments doesn't compile.

- No exception may be pending when a wrapper is called. One that the Java method throws stays pending.
- With several apps in one process, an app can end while C runs for it. Once `art_thread_is_stopping()`, a method or constructor
  wrapper gives 0 or NULL on its threads, without a call into Java and without an exception; field wrappers go
  on working, and give 0 for a NULL object. So check a result before you use it, also after
  `exit_on_exception`: `if (ATL_ONE_PROCESS && !window)`.
- `jc_class` returns a reference that the table owns: don't delete it.
- `jc_overrides(env, view, JC_View_onDraw)` says whether the object's class has its own version of a method.

After a call that may throw, `exit_on_exception` (`src/api-impl-jni/util.h`) treats the exception as uncaught
by the app: its uncaught exception handler runs, a report is written, and the app ends with status 10. With one app in
the process the call doesn't return. With several it returns, with the thread stopping and the exception cleared: check
results as above. A thread of no app goes on, after a report. Where Android logs the exception and goes on,
as for a SQL function, `clear_app_exception` prints and clears it. In a native that Java called, release what you hold
and return with the exception pending: the caller may catch it. When that native calls the app back, the exception goes
to the caller only if Android's does (`PopupMenu.dismiss()`); a callback that Android runs from the main loop ends the app.

An app ends through `src/shared/app_end.h` only: `atl_app_end` for a normal end, `atl_app_failed` for an exception.
The first end counts, and later ones change nothing. With several apps in one process a thread of ATL then stops the
app's threads, ends its services and lets go of its Java objects; the host hears `ending` at once and `ended` when
that is over, also when a thread of the app is left over. What C keeps for an app has to go there too: an object of
the app in a global reference goes in `atl_app_release`, a thread or a service in `atl_app_services_end`, and a static
Java collection drops the app's entries in `clean_up_java`. The `exits:garbage-*` rows fail when something that
`Holder.java` of the `exits` APK uses still holds an ended app: a new service or static gets a use there.

What a person does (a touch, a key, Back, an alert's button, a picker's answer) goes to the app's main thread through
`atl_input_post` (`src/shared/watchdog.h`) instead of `loop_main_post`. With several apps in one process that is how
an app that hangs is found: an input is answered once the function and the messages it sent have run. A main thread
that waits for a person's answer in a system dialog says so with `atl_watch_person`. A new way for input gets a
`way-*` row in `tests/app-ui/hangs/hangs.py`.

`tests/app-ui/crashes/native.py` makes each such call fail on the usual paths of an app. When you add C that calls
Java elsewhere, add its path there.

A `Get*Chars` or `Get*ArrayElements`, a new string or array, and `jstring_to_utf8` give NULL with an exception
pending when there is no memory. Look at each result before the next call: `if (!chars) return;`, and after
`jstring_to_utf8`, whose NULL may also be a null string's, `if (!text && (*env)->ExceptionCheck(env)) return;`.

`tools/dine test unit` checks these rules: it fails on a raw lookup in the C code, on a member in the list that
no C code uses and on such a result that isn't looked at.

## Where a test goes

| The change | Suite | Place |
|---|---|---|
| what an `android.*` API returns or does | `tools/dine test app-code` | `tests/app-code/<area>/`, JUnit 3: its README lists the areas |
| what an app shows, input, back, windows, several apps | `tools/dine test app-ui` | `tests/app-ui/`: a scenario in Python, an APK in `apks/` |
| C code without a VM: a loop, a backend, a service | `tools/dine test native` | `tests/<part>/<name>_test.c`, and an entry in `meson.build` |
| install, query and removal of packages | `tools/dine test package` | `tests/package/` |

The folders `app-code`, `app-ui`, `native` and `package` under `tests/` have a README each. A new test
has to pass. `--update-expectations`, in a run without a filter, adds it to the suite's list, so that a later
run without it counts as a regression: [`tests/harness/README.md`](../../tests/harness/README.md),
"Baselines". Let a new test fail once without your change.

## Code style

AOSP's files keep AOSP's formatting, also where we changed them. This is for our own C and Java. No tool
checks it.

Both languages:

- Tabs for indentation.
- `if (x)`, `for (…)`, `while (…)`, `switch (…)`: a space before the parenthesis. None in a call: `f(x)`.
- The brace of an `if`, a loop or a `switch` is on the same line, and so is `} else {`.
- No braces round a body of one line.
- There is no fixed limit for a line; most stay under 140 columns.
- A new file starts with `SPDX-License-Identifier: MIT` in a comment.
- A comment says what the code can't show: a trap, who owns something, which thread calls.

C and Objective-C:

- The opening brace of a function is on a line of its own.
- `type *name`, with the star at the name.
- `snake_case` for functions, variables and types; `UPPER_CASE` for macros and enum values. A slot's functions
  start with the slot's name: `ui_view_layout`, `loop_main_post`.
- `struct foo` is written out, without a typedef.
- `static` for everything that only one file uses.
- `bool` from `<stdbool.h>`; `if (!p)` rather than a comparison with `NULL`.
- Headers have include guards.

```c
static struct entry *entry_find(struct entry *first, int id)
{
	for (struct entry *entry = first; entry; entry = entry->next) {
		if (entry->id == id)
			return entry;
	}
	return NULL;
}
```

Java:

- The opening brace of a class or a method is on the same line.
- `camelCase` for methods. Classes that belong to ATL and not to Android are named `ATL…`; most are in
  `android.atl`.

## Running an app

From the installed gtk build, in the superproject's root:

```sh
source env.sh
DINE_PREFIX=$PWD/out/linux/appdata android-translation-layer third_party/apks/demo_app.apk -X -Xint
```

`-l <class>` starts another activity than the launcher's; the package's parts are separated by `/` or `.`:
`-l com/example/demo_application/MainActivity`. `--help` lists the other options.

The headless build runs from its build folder. With `-c` it takes commands on stdin; an unknown one, such as
`help`, prints the list. In headless-one `@2 back` goes to the second app of the command line,
`back` to the first, and `start <activity> <apk>` starts one more:

```sh
source env.sh
APK=$PWD/third_party/apks/demo_app.apk
export DINE_PREFIX=$PWD/out/linux/appdata-headless RUN_FROM_BUILDDIR=1
cd out/linux/build/dine-atl-headless
./android-translation-layer -c -X -Xint "$APK"
```

For breakpoints, the view tree and taps by script there is `tools/dine dbg` (the superproject's
[`README.md`](../../README.md)). `JDWP_LISTEN` lets a Java debugger attach. `Envs.md` has more switches.

## Reading the log

What an app logs with `android.util.Log`, and what the framework logs, goes to the terminal:

```
I/Activity( 1234): onResume
```

That is the priority, the tag, the process id and the message. Lines below `I` (info) are left out by default.
`ANDROID_LOG_TAGS` changes that with a list of `tag:priority`, where `*` is every other tag, and the
priorities are `v`, `d`, `i`, `w`, `e`, `f` and `s` for silent:

```sh
ANDROID_LOG_TAGS='*:v' …               # everything
ANDROID_LOG_TAGS='*:s Activity:i' …    # one tag only
```

`ANDROID_PRINTF_LOG=process` puts the process id before the message and the tag behind it.

Lines without that form come from C code. Some to know:

- `<slot>: none …`: the build has the `none` backend for a slot, and the app used it. Each call prints this
  once.
- `java.lang.UnsatisfiedLinkError`: the build has no such native. Many natives are in the gtk build only.
- `atl: app exception cleared:`: an exception that Java code threw to C, with its stack trace; the app goes
  on. Android logs that one too, or it comes from ATL's own code.
- Exit code 10: an exception that the app didn't catch. Its stack trace is above.
