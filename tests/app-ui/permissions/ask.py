# SPDX-License-Identifier: MIT
"""The question for a permission on the phone's screen, in the permissions APK (apks/permissions/), whose AskActivity asks for the
location, or for it and the microphone at once. What an answer does is app-code's; the finger only denies, so that iOS's own question
never comes. Both rows deny the location: the second one's questions are those of an app that nobody answered yet only when
Dine's reset between two rows took the answers back."""


from scenario import Scenario, Start, check, gone, shows, source, tap, wait

ASK = Start(source("permissions"), "dev/dine/permissions/AskActivity")
QUESTION = "Allow permissions to {}?"
LOCATION, MICROPHONE = QUESTION.format("access this device's location"), QUESTION.format("record audio")
AGAIN = "Deny & don\u2019t ask again"


def questions(*wanted: str):
    """These were asked, in any order: AOSP keeps the groups of one request in an ArrayMap."""
    def asked(ctx) -> str | None:
        got = sorted(m[1] for m in ctx.matches(r'^dialog: presented "(Allow .*)"$'))
        return None if got == sorted(wanted) else f"asked {got}, want {sorted(wanted)}"
    return check(asked)


SCENARIOS = [
    # GrantPermissionsActivity: once denied, the question has a third button, which ends the questions
    Scenario("ask-ios", ASK, targets=("ios",), steps=[
        shows("location"),
        tap("location"),
        shows(LOCATION),
        gone(AGAIN, 0),
        tap("Deny"),
        wait(r"^ask: \[-1\]$"),
        tap("location"),
        shows(LOCATION),
        tap(AGAIN),
        wait(r"^ask: \[-1\]$"),
        gone(LOCATION),
        tap("location"),
        wait(r"^ask: \[-1\]$"),
        questions(LOCATION, LOCATION),
    ]),
    Scenario("ask-two-ios", ASK, targets=("ios",), steps=[
        shows("both"),
        tap("both"),
        *(step for _ in range(2) for step in (
            wait('^dialog: presented "Allow '),
            gone(AGAIN, 0),
            tap("Deny"))),
        wait(r"^ask: \[-1, -1\]$"),
        questions(LOCATION, MICROPHONE),
    ]),
]
