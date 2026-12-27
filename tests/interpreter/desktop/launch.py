#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""launch.py <package> <atl> <apk> <options>: installs the APK, writes the desktop entry and the service file ATL's own
install would, on a private bus, and starts the entry as a desktop does. Ends with the app's exit status."""

import os
import shlex
import subprocess
import sys
import tempfile
import time
from pathlib import Path

BUS = """<!DOCTYPE busconfig PUBLIC "-//freedesktop//DTD D-Bus Bus Configuration 1.0//EN"
 "http://www.freedesktop.org/standards/dbus/1.0/busconfig.dtd">
<busconfig>
  <type>session</type>
  <listen>unix:tmpdir=/tmp</listen>
  <servicedir>{services}</servicedir>
  <policy context="default">
    <allow send_destination="*" eavesdrop="true"/>
    <allow eavesdrop="true"/>
    <allow own="*"/>
  </policy>
</busconfig>
"""


def on_the_bus(entry: str, status: str) -> int:
    subprocess.run(["gio", "launch", entry], check=True)
    while not os.path.exists(status):   # the row's own time limit ends a wait for ever
        time.sleep(0.05)
    return int(Path(status).read_text())


def main(package: str, atl: str, apk: str, *options: str) -> int:
    subprocess.run([atl, "--install-internal", apk], check=True)
    with tempfile.TemporaryDirectory() as tmp:
        dir = Path(tmp)
        run = dir / "run"
        run.write_text(f"#!/bin/sh\ncd {shlex.quote(os.getcwd())}\n{shlex.join([atl, *options, '--package', package])}\n"
                       f"echo $? > {dir}/status.part\nmv {dir}/status.part {dir}/status\n")
        run.chmod(0o700)
        entry = dir / f"{package}.desktop"
        entry.write_text(f"[Desktop Entry]\nType=Application\nName={package}\nExec={run}\nDBusActivatable=true\n")
        services = dir / "services"
        services.mkdir()
        (services / f"{package}.service").write_text(f"[D-BUS Service]\nName={package}\nExec={run}\n")
        bus = dir / "bus.conf"
        bus.write_text(BUS.format(services=services))
        return subprocess.run(["dbus-run-session", f"--config-file={bus}", "--", sys.executable, __file__, "--on-the-bus",
                               str(entry), str(dir / "status")]).returncode


if __name__ == "__main__":
    sys.exit(on_the_bus(*sys.argv[2:]) if sys.argv[1] == "--on-the-bus" else main(*sys.argv[1:]))
