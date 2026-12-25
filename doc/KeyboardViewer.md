<!-- SPDX-License-Identifier: MIT -->
# The keyboard viewer

`android.atl.ATLKeyboardViewer` is a tool of this layer, no Android class: no app expects it. It is an activity,
started by hand with the gtk build, that shows an app's on-screen keyboard, the `InputMethodService` that Android
would start for the user's chosen keyboard.

```sh
android-translation-layer <apk> -l android/atl/ATLKeyboardViewer -e kb_class=<class> [-e layershell=off]
```

- `kb_class`: the app's `InputMethodService`, with dots or slashes. Without it, or when the app has no such service
  class, the tool prints its usage and exits with 1.
- `layershell`: by default the keyboard is a layer of the desktop, which takes a compositor with the layer-shell
  protocol. With `off` it is a window of the app, at the bottom.

No test covers it, and nothing in this repo starts it.
