# SPDX-License-Identifier: MIT
"""api-impl's static initializers, which all apps of a process share: none may run an app's code, or the first app
to use the class leaves its objects in it, or breaks it for all. Those that can run before the first app
(initialized_early in src/shared/startup.c). dine-art's dine-0024-shared-initializers does the same for the
boot jars; its scan.py and its trap app (apks/isolation-initializers/src/App.java) are used here.

The APK installs its own time zone, security provider, log handler, class loader and so on in the first code of it
that runs, then initializes every class of api-impl. An initializer that asks for the app's Application hangs there,
as that isn't attached yet: the row ends without "initializers: done". The per-process build initializes none early:
there the traps have to be reached.

`deep`: another app's first run uses each class for the first time at the end of a full stack, then its second uses them all
(dine-art's dine-0055-initializer-overflow does it for the boot jars)."""

import re
import subprocess
import sys

from apk import HEADLESS
from common import PREFIX, ROOT
from scenario import Scenario, Start, absent, check, ends, home, logged, on, only, restore, source, start, tap, wait
from shared import WATCH

APK = source("isolation-initializers")
ACTIVITY = "dev/dine/isolationinitializers/MainActivity"
START = Start(APK, ACTIVITY)
OVERFLOWS = (source("isolation-overflows"), "dev/dine/isolationoverflows/MainActivity")
SCAN = ROOT / "dine-art/tests/runtime/authored/dine-0024-shared-initializers/scan.py"
STARTUP = ROOT / "dine-atl/src/shared/startup.c"
EARLY = re.findall(r'"([\w.$]+)"', re.search(r"initialized_early\[\] = \{(.*?)\};", STARTUP.read_text(), re.S)[1])


def _nested(outer: str, names: str) -> list[str]:
    return [outer + name for name in names.split()]


# Classes that the scan names and whose initializers were read: they run no app's code.
JUDGED = {
    # maps and sets of strings, numbers, enums and shared classes
    "android.app.Notification", "android.content.pm.PlatformPermissions", "android.graphics.Color",
    "android.graphics.Typeface", "android.media.AudioFocusRequest", "android.media.MediaCodecInfo$AudioCapabilities",
    "android.media.MediaCodecInfo$VideoCapabilities", "android.net.NetworkInfo", "android.net.wifi.WifiInfo",
    "android.os.SystemProperties", "android.text.Html$HtmlParser", "android.text.HtmlToSpannedConverter",
    # strings split, encoded or parsed: only charsets of the VM's own, no charset provider is asked
    "android.atl.ATLMediaCodec", "android.atl.ATLPaths", "android.os.Build", "android.os.storage.StorageManager",
    "android.security.keystore.KeyGenParameterSpec",
    # a parser of shared classes, by its name
    "android.util.Xml$XmlSerializerFactory",
    # a time zone of its own, never the default one
    "android.hardware.GeomagneticField",
    # locales by their tags
    "android.os.LocaleList",
    # the framework's own resources
    "android.atl.ATLLoadedApp$SystemApplication", "android.net.ConnectivityManager$SupportedTypes", "android.text.AutoText",
    # a pool that makes no thread: each app has its own behind it
    "android.os.AsyncTask",
    # atl_vm_init needs it first of all
    "android.content.Context",
    # Uris put together from strings
    "android.provider.CalendarContract$SyncState",
    *_nested("android.provider.ContactsContract$", """AggregationExceptions CommonDataKinds$Callable
        CommonDataKinds$Contactables CommonDataKinds$Email CommonDataKinds$Phone CommonDataKinds$StructuredPostal Contacts
        Data DataUsageFeedback DeletedContacts Directory DisplayPhoto Groups MetadataSync MetadataSyncState PhoneLookup
        Profile ProfileSyncState ProviderStatus RawContacts RawContactsEntity Settings StatusUpdates StreamItems SyncState"""),
    *_nested("android.provider.MediaStore$", """Audio$Albums Audio$Artists Audio$Genres Audio$Media Audio$Playlists
        Downloads Files Images$Media Images$Thumbnails Video$Media Video$Thumbnails"""),
    *_nested("android.provider.Settings$", "Global Secure System"),
    *_nested("android.provider.Telephony$", "Mms Mms$Part Mms$Rate MmsSms$PendingMessages Threads"),
}


def scanned(ctx) -> str | None:
    """Each class of api-impl whose initializer may call an app's code, by its dex, is on one of the two lists."""
    jar = HEADLESS / "api-impl.jar"   # every build has this one
    boot = [j for j in sorted((PREFIX / "lib/java/dex/art").glob("*.jar")) if not re.search("junit|hamcrest", j.name)]
    found = subprocess.run([sys.executable, SCAN, *boot, jar], capture_output=True, text=True, check=True).stdout.split()
    dex = subprocess.run(["dexdump", jar], capture_output=True, check=True).stdout.decode("utf-8", "replace")
    own = {name.replace("/", ".") for name in re.findall(r"^  Class descriptor  : 'L(.*);'$", dex, re.M)}
    named = own.intersection(found)
    if not named >= {*EARLY}:
        return f"the scan missed {', '.join(sorted({*EARLY} - named))}"
    if new := sorted(named - {*EARLY} - JUDGED):
        return (f"can the initializers of these call an app's code? {', '.join(new)}. Read them: those that can go to "
                f"initialized_early in {STARTUP}, the others to JUDGED in {__file__}")
    return None


INITIALIZED = (r"^initializers: \d{4,} classes of api-impl\.jar$", "^initializers: done$")
BROKEN = r"^[\w.$]+: [\w.$]+(Error|Exception)\b"

SCENARIOS = [
    # one_process: the row is about the build that initializes nothing early
    Scenario("initializers-traps", START, one_process=False, steps=[
        ends(0),
        logged(*INITIALIZED, *(rf" in the initializer of {re.escape(name)}$" for name in EARLY)),
        absent(BROKEN),
    ]),
    Scenario("initializers-early", START, targets=("headless-one", "ios"), own_process=True, steps=[
        wait(*INITIALIZED),
        only("ios", wait("nav: container dismissed exit")),
        ends(0),
        absent(" in the initializer of ", BROKEN),
        only("headless-one", check(scanned)),
    ]),
    Scenario("initializers-deep", WATCH, targets=("headless-one", "ios"), own_process=True, timeout=120, steps=[
        wait("^watch ready$"), *home(1),
        start(*OVERFLOWS), on(2, ends(0)),
        logged(r"^initializers: \d{4} first uses at the end of a stack, \d{4,} overflows$"),
        start(*OVERFLOWS), on(3, ends(0)),
        logged(r"^initializers: used \d{4} classes$"), absent(BROKEN),
        on(1, restore()), only("ios", wait("nav: container shown bystander")), on(1, tap("finish")), on(1, ends(0)), ends(0),
    ]),
]
