<!-- SPDX-License-Identifier: MIT -->
# Licensing of dine-atl

The fork's own code is MIT (`../LICENSE`). Code by others keeps its license. Nobody with legal training has reviewed this.

## What is MIT

- A file marked `SPDX-License-Identifier: MIT`: all of it.
- In a file with a "Portions Copyright" notice, marked `MIT AND Apache-2.0` or not: all but the parts that the notice, the marks in the file or its row in
  [`AOSP.md`](AOSP.md) name as AOSP's or Skia's. A row that says "the whole file" leaves only our edits.
- Lia Va's edits inside a file under another license. The file as a whole keeps that license.
- Test data, and what the build generates from MIT files.

## What isn't

| What | Where | License | Text |
|---|---|---|---|
| AOSP code | files with AOSP's full header, and the named parts of files with a "Portions Copyright" notice; [`AOSP.md`](AOSP.md) lists the fork's ports | Apache 2.0 | [`LICENSE-APACHE-2.0.txt`](LICENSE-APACHE-2.0.txt), [`NOTICE-AOSP.txt`](NOTICE-AOSP.txt) |
| AOSP resources | `res/framework-res/`, `res/fonts.xml` | Apache 2.0 | the same, and `res/framework-res/NOTICE` |
| parts of Skia | the four files that name `LICENSE-SKIA.txt` | BSD 3-Clause | [`LICENSE-SKIA.txt`](LICENSE-SKIA.txt) |
| time formatting from Berkeley's `strftime`, through AOSP | `src/api-impl/android/text/format/TimeFormatter.java` | the notice of the University of California, 1989 | [`NOTICE-UCB.txt`](NOTICE-UCB.txt) |
| TagSoup | `src/api-impl/org/ccil/cowan/tagsoup/` | Apache 2.0 | `LICENSE-APACHE-2.0.txt` |
| Wayland protocols | `protocol/*.xml` | permissive | the notice in each file |

A file with no mark is generated, a license text, test data, in a format without comments, or AOSP's: a resource, or one of the sources that have no
header in AOSP either (`AOSP.md` names those).

## What has to be MIT

- **Every new file that we write.** Its first lines say `SPDX-License-Identifier: MIT`.
- **Our lines in any other file.** They need no mark.
- **Not ported code.** A port from AOSP or Skia keeps its notice and gets a row in `AOSP.md`. A file of ours that takes parts from one names
  the source in a "Portions Copyright" notice; its `SPDX` line, if it has one, says `MIT AND Apache-2.0` (`BSD-3-Clause` for Skia).
- **Never in this repo:** code copied or translated from upstream ATL, or other GPL code. Build upstream's behaviour from a description or from AOSP.

## History

The commit that added this folder replaced the GNU GPL version 3 in the repo's top folder with the MIT license. All of this holds for it and later
commits. Earlier commits contain upstream ATL's code and stay under the GPL version 3, whose text they carry.

Upstream's code was rewritten, mostly in clean rooms, or replaced by AOSP's. 1,579 lines in 216 code and build files still equal upstream's: lines that AOSP has
too, declarations with fixed names, `#include` lines, other single statements, and four short runs of 3 to 5 lines.

- The authors in closed rooms couldn't read the files they replaced, but could read other old files of the project. Four authors had only an
  instruction, no closed room.
- Files from our normal sessions were written with upstream's code at hand. Readers compared 270 of them with it: parts of 9 were derived and 10 were
  unsure, all rewritten since. Of the tests, only the 526 code files were compared, by a script.
- The models that wrote the code may have been trained on upstream's.

The specs, the session logs, the list of equal lines and what all that doesn't
prove are in the dine repo:
<https://github.com/MiloLug/dine/tree/main/licensing/reimplementation-logs/gpl-purge-1>
