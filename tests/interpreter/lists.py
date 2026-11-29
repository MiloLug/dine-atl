"""The widgets APK's ListsActivity (../headless/widgets/): a ListView scrolled by 600 px shows row 11
first of 12 (headless text metrics are fixed, so the scroll has one right answer), and ATL stays up
15 s after."""

from scenario import Scenario, Start, pause, source, wait

SCENARIOS = [
    Scenario("main", Start(source("widgets"), "dev/dine/widgets/ListsActivity"), steps=[
        wait(r"^lists first 11 of 12 shown$"),
        pause(15),
    ]),
]
