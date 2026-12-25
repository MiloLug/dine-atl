<!-- SPDX-License-Identifier: MIT -->
# Classes of Google Play's app libraries

Google publishes two libraries as source that an app compiles into itself. ATL has five of their
classes, under the names the libraries use:

| Class | Library | What ATL's does |
|---|---|---|
| `com.google.android.vending.licensing.LicenseChecker` | License Verification Library: asks Google Play whether the user bought the app | `checkAccess` calls `allow(0x0100)`, the library's "licensed", at once |
| `com.google.android.vending.licensing.LicenseCheckerCallback` | the same | the interface the app implements to hear the answer |
| `com.google.android.vending.licensing.Policy` | the same | the interface that judges an answer; ATL calls none |
| `com.google.android.vending.expansion.downloader.IDownloaderClient` | APK Expansion downloader: fetches a game's `.obb` files | the interface that hears the progress; ATL calls none |
| `com.google.android.vending.expansion.downloader.impl.DownloaderService` | the same | the base of the app's download service; it downloads nothing |

Who expects them: paid apps from Google Play carry the first library, games with expansion files the
second. No known app needs ATL's copies (unchecked beyond the APKs of `docs/first-run.md`, which
don't name them).

**ATL's classes hide the app's.** ATL's libraries come first in an app's class path, so an app that
brings its own copy of a library gets ATL's class for these five names and its own for the rest of
the library. A member of the original that is missing here is then missing for the app.

The packages `com.google.android.gms` and `com.android.vending` that `ATLGStub` makes are something
else: stand-ins for Google's installed apps.
