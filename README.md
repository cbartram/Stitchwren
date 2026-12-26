# Stitchwren

An open source Mac app for machine embroidery. It will let you browse designs, combine them, change thread colors, add
names, and save files that your machine can sew. It is designed for the Brother SE700 first.

**Status:** early development. The file reading and writing works in tests and hasn't been tried on a machine yet, so
please don't sew anything you care about with it. The window is still an experiment.

## Build
Any Java from version 17 on can start the build. It downloads Java 25 by itself.

```bash
./gradlew build                                        # compile and run all tests
./gradlew :cli:run --args="info design.pes"            # command line tool: info, render, convert, validate, sewtest
./gradlew :cli:run --args="sewtest --out sewtest"      # test files for docs/sewing-checklist.md
./gradlew :app:run                                     # the drawing experiment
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

## Documents
- [Sewing checklist](docs/sewing-checklist.md): nine test files to run on the real machine
- [Installing on a Mac](docs/install-mac.md)
- [File format notes](docs/file-formats.md)
- [Drawing experiment](docs/drawing-experiment.md)

## License
GPL 3.0 only, see [LICENSE](LICENSE). Ported code and libraries are listed in [NOTICE.md](NOTICE.md).
