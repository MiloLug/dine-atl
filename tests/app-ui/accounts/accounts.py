# SPDX-License-Identifier: MIT
"""The accounts APK (apks/accounts/): its sections log `system: <feature> <step> <result>`, then
`system done`, and MainActivity finishes, so ATL exits 0 by itself. The clipboard section writes
before it reads, so on the phone no read shows iOS's paste prompt; its host part runs on the test
host clipboard on every target. What only a person can check (pasting into and from other apps)
`ByHandActivity` (the "system by hand" tile) shows. The keystore section generates keys in the
host's store, AndroidKeyStore's ciphers and MACs taking them, Bouncy Castle a plain key. The
accounts section adds, reads and removes an account of the APK's own type. The
wallpaper section sets the test wallpaper only, the push section registers only where no
distributor is listed: no row touches the machine's wallpaper or a real distributor."""

from scenario import Scenario, Start, absent, ends, logged, only, source, wait

START = Start(source("accounts"), "dev/dine/accounts/MainActivity")

OWN = r"dine label\|dine text\|<b>dine</b> text\|https://example\.com/dine\|#Intent;action=dev\.dine\.accounts\.PASTE;end"

CLIPBOARD = logged(
    "^system: clipboard same-manager true$",
    rf"^system: clipboard own-read {OWN}\|text/html,text/uri-list,text/vnd\.android\.intent items 1$",
    "^system: clipboard own-timestamp-set true$",
    "^system: clipboard has true$",
    "^system: clipboard has-text true$",
    "^system: clipboard get-text dine text$",
    "^system: clipboard description dine label$",
    "^system: clipboard listener-calls 1$",
    "^system: clipboard cleared-has false$",
    "^system: clipboard cleared-read null$",
    "^system: clipboard listener-calls 2$",
    r"^system: clipboard set-text null\|plain\|null\|null\|null\|text/plain items 1$",
    "^system: clipboard listener-calls 3$",
    "^system: clipboard host listener-calls 1$",
    "^system: clipboard host description null text/html 2$",
    r"^system: clipboard host read null\|outside text\|<i>outside</i> text\|https://example\.com/outside\|null"
    r"\|text/html,text/uri-list items 1$",
    r"^system: clipboard host html-only null\|only html\|<b>only html</b>\|null\|null\|text/html items 1$",
    r"^system: clipboard host item dine text\|<b>dine</b> text\|https://example\.com/dine$",
    "^system: clipboard host content-item null$",
    r"^system: clipboard host content-read content\|null\|null\|content://dev\.dine\.accounts\.none/a\|null"
    r"\|text/uri-list items 1$",
    "^system: clipboard host listener-calls 4$",
    "^system: clipboard after-host has true$",
    r"^system: clipboard after-host read null\|dine text\|<b>dine</b> text\|https://example\.com/dine\|null"
    r"\|text/html,text/uri-list items 1$",
)

KEYSTORE = logged(
    "^system: keystore cleared contains false false$",
    "^system: keystore aes-key AES encoded null$",
    "^system: keystore aes-encrypt AndroidKeyStoreBCWorkaround iv 12$",
    "^system: keystore aes-decrypt dine secret$",
    "^system: keystore hmac AndroidKeyStoreBCWorkaround tag 32 same true$",
    "^system: keystore aliases true true size true$",
    "^system: keystore contains true false$",
    "^system: keystore created recent true$",
    "^system: keystore deleted contains false key null size 1$",
    "^system: keystore plain-key AndroidOpenSSL$",
)

ACCOUNTS = logged(
    r"^system: accounts first-list ms \d+$",
    r"^system: accounts first-remove ms \d+$",
    "^system: accounts add true again false$",
    "^system: accounts list 1 same true$",
    "^system: accounts password same true token same true$",
    "^system: accounts remove true left 0$",
)

WALLPAPER = logged(
    "^system: wallpaper service true true$",
    "^system: wallpaper test allowed true$",
    "^system: wallpaper set 4x3 ffff0000$",
    "^system: wallpaper recycled Can't compress a recycled bitmap$",
)

PUSH = logged(
    "^system: push register answers 0$",
    r"^system: push endpoint dine-hook https://push\.example/dine main true$",
    "^system: push message dine-hook 0001ff main true$",
    "^system: push hook answers 2$",
)

# no wallpaper an app sets, no distributor
NO_HOST = logged(
    "^system: wallpaper host allowed false supported false$",
    "^system: wallpaper host set done$",
    "^system: push distributors 0$",
)

SCENARIOS = [
    Scenario("main", START, targets=("headless", "gtk"), steps=[
        ends(0),
        logged("^system done$"),
        CLIPBOARD,
        KEYSTORE,
        ACCOUNTS,
        WALLPAPER,
        PUSH,
        only("headless", NO_HOST),
        only("gtk", logged(
            "^system: wallpaper host allowed true supported true$",
            "^system: push distributors 1$",
        )),
        only("headless", absent("^system: none wallpaper set$")),
        only("headless", logged(
            "^system: none clipboard count$",
            "^system: none clipboard kinds$",
            "^system: none clipboard read$",
            "^system: none clipboard write$",
            "^system: none keystore delete$",
            "^system: none keystore get$",
            "^system: none keystore put$",
            "^system: none keystore aliases$",
            "^system: none keystore clear$",
            "^system: none wallpaper allowed$",
            "^system: none push export$",
            "^system: none push available$",
            "^system: none push register$",
        )),
    ]),
    Scenario("main-ios", START, targets=("ios",), steps=[
        wait("system done", "nav: container dismissed exit"),
        ends(0),
        CLIPBOARD,
        KEYSTORE,
        ACCOUNTS,
        WALLPAPER,
        PUSH,
        NO_HOST,
        logged("^system: ios push: no distributor$"),
    ]),
]
