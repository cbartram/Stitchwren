# Stitchwren

An open source Mac app for machine embroidery. It will let you browse designs, combine them, change thread colors, add
names, and save files that your machine can sew. It is designed for the Brother SE700 first.

**Status:** early development. The file reading and writing works in tests and hasn't been tried on a machine yet, so
please don't sew anything you care about with it. The window is new and still simple.

## Download
The app for Macs with Apple silicon is on the [releases page](https://github.com/cbartram/Stitchwren/releases).
[Installing on a Mac](docs/install-mac.md) has the steps.

## Build
Any Java from version 17 on can start the build. It downloads Java 25 by itself.

```bash
./gradlew build                                        # compile and run all tests
./gradlew :cli:run --args="info design.pes"            # command line tool: info, render, convert, validate, sewtest
./gradlew :cli:run --args="sewtest --out sewtest"      # test files for docs/sewing-checklist.md
./gradlew :app:run                                     # the app, --args="--drawlab" for the drawing experiment
./gradlew :app:packageApp                              # app/build/package: .dmg on a Mac, app folder on Windows
./gradlew :formats:oracle                              # compare with pyembroidery, see tools/oracle
./gradlew :render:test -PupdateGoldenImages            # draw the pictures in render/src/test/golden again
```

## Modules
| Module | Contents |
|---|---|
| `core` | Geometry, threads and the stitch plan. Depends on nothing |
| `formats` | PES and DST |
| `engine` | Machine profiles and validation |
| `render` | Draws any part of a stitch plan to an image, at any size and without JavaFX |
| `files` | Reads designs from disk, and writes them only after validation |
| `cli` | Command line tool |
| `app` | JavaFX |

`core`, `formats`, `engine` and `render` never use JavaFX. A test in `app` enforces this.

## Releases
The version is in `gradle.properties`, as three numbers. To release it, push a tag with the same version and a `v` in
front, such as `v0.2.0`. The workflow publishes a pre-release with the `.dmg` that passed the tests, the signature check
and the start of the app. If the tag and the version differ, nothing is published.

A Mac refuses app versions that start with 0, so the app on the Mac has the version with 1 added to the first number:
0.2.0 is 1.2.0 and 1.0.0 is 2.0.0.

## Documents
- [Sewing checklist](docs/sewing-checklist.md): nine test files to run on the real machine
- [Installing on a Mac](docs/install-mac.md)
- [File format notes](docs/file-formats.md)
- [Drawing experiment](docs/drawing-experiment.md)
- [How the app is put together](docs/app-structure.md)

## License
GPL 3.0 only, see [LICENSE](LICENSE). Ported code and libraries are listed in [NOTICE.md](NOTICE.md).
