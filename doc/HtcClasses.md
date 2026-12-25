<!-- SPDX-License-Identifier: MIT -->
# HTC's classes

Two classes in `src/api-impl/com/htc/` are HTC's, not Android's. Nothing in this repo uses them: they are there for
apps written for HTC phones, which expect them on the device.

What HTC's own classes contain, and which apps need them, comes from no source we can read: that is marked unverified.

## `com.htc.widget.HtcAlertDialog`

- **Whose.** A class of HTC's Sense SDK.
- **Which apps.** Apps made for HTC phones that use it in place of `android.app.AlertDialog`. No such app is named or
  tested here (unverified).
- **What ours answers.** A subclass of the platform's `AlertDialog`, so it looks and behaves as that one. Its `Builder`
  takes a title, a message, an icon, a positive and a negative button, the texts as text or as resource ids. Each
  setter returns the builder, and `create()` returns the dialog, not shown.
- **What it lacks.** Every other member of HTC's class: an app that calls one gets a `NoSuchMethodError`.

## `com.htc.util.htcresutil.resutil`

- **Whose.** HTC's as well.
- **Which apps.** HTC's own apps, the game Teeter among them, look the class up (unverified).
- **What ours answers.** The class can be loaded. It has no members.
