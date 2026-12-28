# Notices

Stitchwren is licensed under the GNU General Public License, version 3 only. See [LICENSE](LICENSE).

## Ported code and data

### pyembroidery
- **Source:** https://github.com/EmbroidePy/pyembroidery, version 1.5.1, commit `c16d1b46390a1632ee36ff98eb8b3ec01934a8e9`
- **License:** MIT
- **Ported into** `formats`:
  - `PecPalette`: the 64 thread colors from `EmbThreadPec.py`, and the color distance from `EmbThread.py`
  - `PesObjects`: the design objects from `PesWriter.py`
  - `DstRecord` and `DstCodec`: the record bits, header fields and trim sequence from `DstReader.py` and `DstWriter.py`

```
MIT License

Copyright (c) 2018 

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

### Brother WiFi protocol
No code is copied. The form of the requests and the reading of the answers in `wifi` follow these projects, all read on
2026-12-27:

- [mac-stitch-drop](https://github.com/george-vice/mac-stitch-drop), MIT, Copyright (c) 2026 george-vice: the three
  requests and their headers, from `core/README.md` and `core/brother_send.py`
- [Ember Bridge](https://github.com/EmberSoftwareInc/ember-bridge), MIT, Copyright (c) 2026 EmberSoftwareInc and
  contributors: the multipart form, the tags of the status answer, the waiting times and the fields of `/info`, from
  `src-tauri/src/brother`
- [ZigZag](https://github.com/simpsoka/zigzag), Apache 2.0: notes on the machine's screen, from `docs/machines.md`, and
  the second form of the status and send requests, from `src/machine/wlan.rs`. ZigZag's text says that this is how
  DDT 1.2.0, Brother's program, sends them, and names the descriptions that it was written from. We read only ZigZag,
  and the owner of Stitchwren allowed it
- [Lilo](https://github.com/Kadwood/lilo), GPL 3.0: compared, the same protocol

## Libraries

These are used unchanged and keep their own licenses.

| Library | License | Part of the app |
|---|---|---|
| OpenJFX (JavaFX) | GPL 2.0 with the Classpath Exception | Yes |
| AtlantaFX | MIT | Yes |
| Jackson | Apache 2.0 | Yes |
| Eclipse Temurin (Java runtime) | GPL 2.0 with the Classpath Exception | Yes, in the packaged app |
| picocli | Apache 2.0 | Command line tool only |
| Lombok | MIT | Build only |
| JUnit, jqwik | EPL 2.0 | Tests only |
| AssertJ, ArchUnit | Apache 2.0 | Tests only |
| pyembroidery | MIT | Development tool only |
