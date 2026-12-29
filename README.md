<!-- PROJECT LOGO -->
<br />
<div align="center">
  <a href="https://github.com/cbartram/Stitchwren/releases">
    <img src="docs/images/logo.png" alt="The Stitchwren logo: a stitched wren standing on a needle" width="180" height="180">
  </a>

<h3 align="center">Stitchwren</h3>

  <p align="center">
    Embroidery software for the Mac, made for the Brother SE700.
    <br />
    <a href="https://github.com/cbartram/Stitchwren/releases">Download</a>
    ·
    <a href="docs/install-mac.md">Install on a Mac</a>
    ·
    <a href="https://github.com/cbartram/Stitchwren/issues">Report a problem</a>
  </p>
</div>

[![Build][build-shield]][build-url]
[![Release][release-shield]][release-url]
[![Contributors][contributors-shield]][contributors-url]
[![Forks][forks-shield]][forks-url]
[![Stargazers][stars-shield]][stars-url]
[![Issues][issues-shield]][issues-url]
[![License][license-shield]][license-url]

---

# Getting Started

Stitchwren is a free and open source app for machine embroidery. It shows your folders of designs as pictures, lets you
put several of them into one hoop, change threads, checks that everything fits the machine, and saves it to a USB drive
that the machine can read. It can also send a design to the machine over your home network.

It is in early development. The first tests on an SE700 and on a Mac look good. On the SE700, a design of the full
100 x 100 mm was accepted, and a design was sewn where it lies in the file, not in the middle. Whether the machine cuts
the thread at a trim isn't known yet. **Try every design on scrap fabric first.**

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/app-dark.png">
  <img src="docs/images/app-light.png" alt="The Stitchwren window with a library of designs, a wren and a star in the hoop, and the list of both designs">
</picture>

## Quick Start

**1. Install the app.** Download the `.dmg` from the
[releases page](https://github.com/cbartram/Stitchwren/releases). It needs a Mac with Apple silicon (M1 or later).
[Installing on a Mac](docs/install-mac.md) has every step, also for the first start.

**2. Pick a design.** Add a folder to the library and double click a picture, or open a `.pes` or `.dst` file. Zoom in
until you see every single stitch.

**Combine designs.** With a design open, **Add design…** puts another one into the hoop. Drag a design to move it,
turn or resize it with its handles, or type its place and size in the tab **Designs**, where you also line designs up
and choose which one is sewn first. Where this puts two parts beside each other that weren't, Stitchwren locks the ends
of the thread and adds a trim before a long jump. The tab **Check** says how many.

**3. Check it.** The tab **Check** on the right says what would go wrong on the machine, and offers a fix where there is
one. A design with an error can't be saved or sent.

![A design that is 4 mm too wide, with the offer to shrink it to fit](docs/images/checks.png)

**4. Change the threads.** Pick a part in the tab **Threads** or on the timeline at the bottom and choose another thread
for it, or match the whole
design to the threads that you own. Your own list can come from a spreadsheet, as a CSV file.

![Three stitched tulips with one of them picked, so that the others fade](docs/images/threads.png)

**Keep your work.** **Save project** (Command S) keeps the design in a `.stitchwren` file, so that you can go on
with it later with everything still editable. The machine can't read a project. The library shows projects beside
designs.

**5. Get it to the machine.** Choose **Save or send…**. For a USB drive, Stitchwren reads the file back from the drive
and compares it with your design before it says that it is saved. Then eject the drive and plug it into the machine.

The same window can send the design over your home network. Choose your machine in the list, or **Find my machine…**
when there is none yet, and click **Send**. A sent design can't be read back, so Stitchwren only says that the machine
accepted it, and keeps nothing on your computer. When no clear answer comes back, it says so, and you look on the
machine before you send it again. The machine gives a sent design another name. Look for it among the designs that
came over the wireless network. Other projects report that it may be gone after the machine was switched off. Sending
was tried on one SE700: the design arrived, opened in the right size and was sewn without a mistake.
Version 0.2.0 only saves to a drive or a folder.

<div align="center">
  <img src="docs/images/save.png" alt="The save dialog after a design was saved to a USB drive" width="460">
</div>

> The pictures were taken on Windows. On a Mac the menu is at the top of the screen. The designs in them were made for
> this project.

**6. Find the right place on the shirt.** Choose **Print a template…** in the File menu (Command P on a Mac). The page
shows the design in its real size with a cross in the middle of the sewing field. Cut it out, lay it on the shirt and
mark where the cross is. Measure the two rulers on the page first: a printer that scales the page by a few percent makes
the template wrong. **No page has been printed on a real printer yet.**

Combining designs and adding names are planned and not built yet.

---

## Building from Source

Any [Java](https://adoptium.net/) from version 17 on can start the build. It downloads Java 25 by itself.

```bash
./gradlew build                                        # compile and run all tests
./gradlew :app:run                                     # the app, --args="--measure" to measure its drawing
./gradlew :app:packageApp                              # app/build/package: .dmg on a Mac, app folder on Windows
```

### Command Line Tool

```bash
./gradlew :cli:run --args="info design.pes"            # also: render, convert, validate, sewtest
./gradlew :cli:run --args="sewtest --out sewtest"      # test files for docs/sewing-checklist.md
./gradlew :cli:run --args="machine info 192.168.1.50"  # also: status, send. See docs/machine-wifi.md
```

### Checks for Developers

```bash
./gradlew :formats:oracle                              # compare with pyembroidery, see tools/oracle
./gradlew :render:test -PupdateGoldenImages            # draw the pictures in render/src/test/golden again
```

### Modules

| Module | Contents |
|---|---|
| `core` | Geometry, threads and the stitch plan. Depends on nothing |
| `formats` | PES and DST |
| `engine` | Machine profiles and validation |
| `render` | Draws any part of a stitch plan to an image, at any size and without JavaFX |
| `files` | Reads designs from disk, and writes them only after validation |
| `wifi` | Sends designs to a Brother machine in the home network. The only module that uses the network |
| `cli` | Command line tool |
| `app` | JavaFX |

`core`, `formats`, `engine` and `render` never use JavaFX. A test in `app` enforces this.

## Guides

- [Installing on a Mac](docs/install-mac.md)
- [Sewing checklist](docs/sewing-checklist.md): eleven test files to run on the real machine
- [How the app is put together](docs/app-structure.md)
- [File format notes](docs/file-formats.md)
- [Project files](docs/project-format.md)
- [Sending over WiFi](docs/machine-wifi.md): the protocol and what is not proven yet
- [Drawing experiment](docs/drawing-experiment.md)

## Built With

* [Java 25](https://adoptium.net/) and [JavaFX](https://openjfx.io/): core language and interface
* [AtlantaFX](https://github.com/mkpaz/atlantafx): the light and dark theme
* [Gradle](https://gradle.org/): build tool

---

## Contributing

Fork the repository, branch from `main`, and open a pull request. `./gradlew build` has to pass. Please don't add
designs that you bought or downloaded: the tests generate their own.

Planned work is in the [issues](https://github.com/cbartram/Stitchwren/issues).

---

## Versioning

The version is in `gradle.properties`, as three numbers. To release it, push a tag with the same version and a `v` in
front, such as `v0.2.0`. The workflow publishes a pre-release with the `.dmg` that passed the tests, the signature check
and the start of the app. If the tag and the version differ, nothing is published.

The page of a release is called "Stitchwren v0.2.0" and gets its text from the part of [CHANGELOG.md](CHANGELOG.md) for
that version: what's new, what's changed and what's fixed. Without such a part the workflow fails, already on `main`. To
see the text before, run `bash .github/scripts/release-notes.sh v0.2.0`.

A Mac refuses app versions that start with 0, so the app on the Mac has the version with 1 added to the first number:
0.2.0 is 1.2.0 and 1.0.0 is 2.0.0.

---

## License

This project is licensed under the [GNU General Public License 3.0](LICENSE), version 3 only. Ported code and libraries
are listed in [NOTICE.md](NOTICE.md).

---

## Acknowledgments

* **[pyembroidery](https://github.com/EmbroidePy/pyembroidery)**: for its knowledge of the PES and DST formats, for the
  Brother thread colors, and as the independent program that our files are compared with

Stitchwren isn't connected to Brother. The names of machines only say what the app works with.

[build-shield]: https://img.shields.io/github/actions/workflow/status/cbartram/Stitchwren/build.yml?branch=main&style=for-the-badge&label=build
[build-url]: https://github.com/cbartram/Stitchwren/actions/workflows/build.yml
[release-shield]: https://img.shields.io/github/v/release/cbartram/Stitchwren?include_prereleases&style=for-the-badge
[release-url]: https://github.com/cbartram/Stitchwren/releases
[contributors-shield]: https://img.shields.io/github/contributors/cbartram/Stitchwren.svg?style=for-the-badge
[contributors-url]: https://github.com/cbartram/Stitchwren/graphs/contributors
[forks-shield]: https://img.shields.io/github/forks/cbartram/Stitchwren.svg?style=for-the-badge
[forks-url]: https://github.com/cbartram/Stitchwren/network/members
[stars-shield]: https://img.shields.io/github/stars/cbartram/Stitchwren.svg?style=for-the-badge
[stars-url]: https://github.com/cbartram/Stitchwren/stargazers
[issues-shield]: https://img.shields.io/github/issues/cbartram/Stitchwren.svg?style=for-the-badge
[issues-url]: https://github.com/cbartram/Stitchwren/issues
[license-shield]: https://img.shields.io/github/license/cbartram/Stitchwren.svg?style=for-the-badge
[license-url]: LICENSE
