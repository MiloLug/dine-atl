#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Make framework-res.apk and the classes android.R, android.Manifest and com.android.internal.R.

Without --update-ids, for ninja: writes --output and --java, and fails unless the package has exactly the
resources and ids of ids.txt. With it: writes ids.txt anew from the resources and makes nothing else.
"""
import argparse
import re
import shlex
import shutil
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
from pathlib import Path

from java_jar import folders_and_files, write_depfile

SOURCE = Path(__file__).resolve().parent.parent / 'res/framework-res'
DEVICE_LEVEL = '29'  # Build.VERSION.SDK_INT


def public_ids(source):
    return {f"android:{item.get('type')}/{item.get('name')}": int(item.get('id'), 16)
            for path in source.glob('res/values/*.xml')
            for item in ET.parse(path).iter('public') if item.get('id')}


def link(aapt2, source, apk, java, work):
    compiled, stable = work / 'compiled.zip', work / 'stable-ids.txt'
    # aapt2 takes an id from --stable-ids over the one a <public> declares, without a word.
    public = public_ids(source)
    write_ids(stable, {(name, number) for name, number in read_ids(source / 'ids.txt')
                       if name not in public and int(number, 16) not in public.values()})
    # -x is package id 0x01. Without AOSP's --enable-sparse-encoding: libandroidfw's code for it is untried here.
    for command in (
        ['compile', '--dir', source / 'res', '-o', compiled],
        ['link', '-x', '--manifest', source / 'AndroidManifest.xml', '-A', source / 'assets',
         '--private-symbols', 'com.android.internal', '--no-auto-version', '--auto-add-overlay',
         '--min-sdk-version', DEVICE_LEVEL, '--target-sdk-version', DEVICE_LEVEL,
         '--stable-ids', stable, '--java', java, '-o', apk, compiled],
    ):
        if subprocess.run([aapt2, *command], stdout=sys.stderr).returncode:
            return False
    return True


def ids_of_package(aapt2, apk):
    """What the package holds: --emit-ids repeats the lines of --stable-ids, stale ones too."""
    dump = subprocess.run([aapt2, 'dump', 'resources', apk], check=True, capture_output=True,
                          encoding='utf-8').stdout
    return {(f'android:{name}', number)
            for number, name in re.findall(r'^    resource (0x[0-9a-f]{8}) (\S+)', dump, re.M)}


def read_ids(path):
    lines = path.read_text(encoding='utf-8').splitlines()
    for number, line in enumerate(lines, 1):
        if not re.fullmatch(r'android:\S+ = 0x[0-9a-f]{8}', line):
            sys.exit(f'{path}:{number}: not "android:<type>/<name> = 0x<8 digits>": {line!r}')
    return {tuple(line.split(' = ')) for line in lines}


def write_ids(path, ids):
    lines = [f'{name} = {number}\n' for name, number in sorted(ids, key=lambda pair: pair[1])]
    path.write_text(''.join(lines), encoding='utf-8')


def report(path, listed, linked, command):
    print(f'{path} is not the list of the linked resources:', file=sys.stderr)
    for name, number in sorted(listed - linked):
        print(f'  only in the list:    {name} = {number}', file=sys.stderr)
    for name, number in sorted(linked - listed):
        print(f'  only in the package: {name} = {number}', file=sys.stderr)
    print(f'If the change is meant, write the list anew: {shlex.join(command)}', file=sys.stderr)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--aapt2', default='aapt2')
    parser.add_argument('--source', type=Path, default=SOURCE)
    parser.add_argument('--update-ids', action='store_true')
    parser.add_argument('--output', type=Path)
    parser.add_argument('--java', type=Path, help='folder for the classes; what it held goes')
    parser.add_argument('--depfile', type=Path)
    args = parser.parse_args()
    outputs = args.output, args.java, args.depfile
    if any(outputs) if args.update_ids else not all(outputs):
        parser.error('give either --update-ids or --output, --java and --depfile')

    ids = args.source / 'ids.txt'
    folders, files = folders_and_files(args.source)
    # Beside the output, so that what is finished can be renamed into place.
    with tempfile.TemporaryDirectory(dir=args.output and args.output.parent) as work:
        work = Path(work)
        apk, java = work / 'apk', work / 'java'
        if not link(args.aapt2, args.source, apk, java, work):
            return 1
        linked = ids_of_package(args.aapt2, apk)
        if args.update_ids:
            write_ids(ids, linked)
            return 0
        listed = read_ids(ids)
        if linked != listed:
            report(ids, listed, linked, [str(Path(__file__).resolve()), '--aapt2', args.aapt2,
                                         '--source', str(args.source.resolve()), '--update-ids'])
            return 1
        write_depfile(args.depfile, args.output, files + folders)
        shutil.rmtree(args.java, ignore_errors=True)
        java.replace(args.java)
        apk.replace(args.output)


if __name__ == '__main__':
    sys.exit(main())
