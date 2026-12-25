<!-- SPDX-License-Identifier: MIT -->
# Intents over D-Bus

On a Linux desktop each app runs in a process of its own. The gtk build lets other programs hand an app an
intent over the session bus: start an activity or a service, or send a broadcast. Notifications use the same
three actions for their buttons. The headless and iOS builds have no D-Bus.

The code: `src/main-executable/actions.c` takes the calls, `src/backends/host/gtk/intents.c` turns an intent
into a D-Bus value and back, and also makes the calls to other apps.

## Address

| | Value | For `org.example.app` |
|---|---|---|
| Bus | the session bus | |
| Name | the app's package name | `org.example.app` |
| Object path | `/`, then the name with each `.` as `/` | `/org/example/app` |
| Interface | `org.freedesktop.Application`, method `ActivateAction` | |

An app owns its name only when its application id is its package name:

- `android-translation-layer --package <package>`, a run of an installed package, takes the package's name, if
  that is a valid application id (it needs a dot, for example).
- A run by APK path has no name on the bus. `--gapplication-app-id=<package>` gives it one.

With the desktop entry, `--install` writes a D-Bus service file, `dbus-1/services/<package>.service` in the
user's data folder, so that a call starts an app that isn't running. `--install-internal` writes none, and
inside Flatpak neither does. The service file runs the app as `--package` does: its main activity starts, then
the action runs.

## Method

`ActivateAction(s action_name, av parameter, a{sv} platform_data)`, from the Desktop Entry Specification.

| `action_name` | Calls on the app's `Application` |
|---|---|
| `startActivity` | `Context.startActivity` |
| `startService` | `Context.startService` |
| `sendBroadcast` | `Context.sendBroadcast` |

`parameter` holds one value, the intent. ATL doesn't read `platform_data`.

GApplication serves the same actions on the same path through `org.gtk.Actions` (`List`, `Describe`,
`Activate`), and its own `Activate` and `Open`. `Activate` brings the window to the front; `Open` starts an
activity with `ACTION_VIEW` for each URI: the one of `--launch-activity` if that was given, else the first
with a filter for the URI's scheme and the category `DEFAULT`. If there is none, the app ends with exit code
10.

## The intent

An intent is a tuple of the type `(sssa{sv}s)`:

| # | Type | Content | Empty |
|---|---|---|---|
| 1 | `s` | the action | none |
| 2 | `s` | the class of the component, with its package: `org.example.app.MainActivity` | none: the app's intent filters choose |
| 3 | `s` | the data URI | none |
| 4 | `a{sv}` | the extras by name | no extras |
| 5 | `s` | the sender's application id | allowed; the receiver doesn't use it |

The component's package is always the receiving app. Categories, flags, the MIME type, the clip data and the
source bounds don't go along.

### Extras

| Type of the value | Becomes in the receiver | Sent by ATL for |
|---|---|---|
| `s` | `String` | a `String` |
| `i` | `int` | |
| `x` | `long` | |
| `ay` | `byte[]` | |
| a tuple | a `Parcelable` | a `Parcelable` |

So an app that sends an intent through ATL passes on its strings and Parcelables only: extras of other types
are dropped without a message. The receiver ignores a value of a type that isn't in the table.

The tuple of a Parcelable is what `Parcel.writeParcelable` writes, value by value: a byte is `y`, an int `i`,
and a string a `b` that says whether there is one, then the `s` if there is. The other types of a Parcel are
made of these: a long is two ints, the high half first. The receiver needs the same class. When a Parcelable
can't be read, the receiver prints the exception and leaves that extra out.

## Results

- `ActivateAction` returns nothing, and returns before the activity or the service starts. A broadcast has
  reached the receivers when it returns.
- A tuple of another type is an `org.freedesktop.DBus.Error.InvalidArgs` error.
- An activity that doesn't exist, or a start that isn't allowed, prints the `ActivityNotFoundException` or
  `SecurityException` in the receiver's log, and the app goes on. The caller hears nothing.
- Any other exception is the app's own and ends the app.
- While the app isn't running yet, or has ended, an action does nothing.

`android:exported` isn't checked: any program of the user's session can start any activity or service of the
app.

## What ATL sends

- `startService` with a component or package that isn't installed in the prefix, or with an action of Google
  Cloud Messaging (`com.google.android.c2dm.…`), goes to that package's name as the action `startService`. The
  app gets null back, whether or not anybody took the call.
- A binding to Google Cloud Messaging's register service: each request in it becomes such a `startService`
  call.
- A notification's click and its buttons carry an action and an intent for the app itself. There ATL writes
  the action's name with GIO's prefix `app.`.

Activities of other apps aren't started this way, and neither are broadcasts to them.

## Example

With an app installed (`android-translation-layer --install-internal <apk>`) and running
(`android-translation-layer --package org.example.app`):

```sh
gdbus call --session --dest org.example.app --object-path /org/example/app \
  --method org.freedesktop.Application.ActivateAction startActivity \
  "[<('', 'org.example.app.DetailActivity', 'https://example.org/1', {'name': <'value'>, 'count': <int32 5>}, '')>]" '{}'
```

This prints `()`, and the activity starts with the two extras.
