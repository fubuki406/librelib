# Linux test container

Runs the full test suite and `librelib doctor` on Linux: Ubuntu 24.04, Temurin JDK 21, the official
`projectlibre_1.9.8_amd64.deb` and DejaVu fonts. Required before closing a milestone (`docs/working-rules.md`).

## Run

From the repository root (Docker Desktop on Windows, or Docker on Linux):

```sh
docker build -t librelib-linux-test docker/linux-test
docker run --rm -v "<repo>:/src:ro" -v librelib-gradle-home:/gradle-home librelib-linux-test
```

- `<repo>` is the absolute repository path. In Git Bash on Windows use `"$(pwd -W)"` and prefix the command with
  `MSYS_NO_PATHCONV=1`; in PowerShell use `"${PWD}"`.
- The repo is mounted read-only and copied to `/work` inside the container (without `build/`, `.gradle/`,
  `vendor/`, `references/`), so the host's build state is not touched.
- The `librelib-gradle-home` volume caches the Gradle distribution and dependencies between runs.
- Extra arguments are passed to Gradle, e.g. `... librelib-linux-test --tests '*Locator*'`.

The output ends with a per-class test summary (tests / skipped / failures / errors) and the doctor report.
Engine tests must show 0 skipped.

### GUI check (required before closing a milestone)

```sh
mkdir -p build/linux-out
docker run --rm -v "<repo>:/src:ro" -v "<repo>/build/linux-out:/out" -v librelib-gradle-home:/gradle-home \
    librelib-linux-test -PguiCheck
```

`-PguiCheck` runs the suite under a virtual display (Xvfb, 1600×1000), and `GuiMatchTest` opens every example
in the real ProjectLibre GUI and compares it with `librelib show` (docs/architecture.md §11). With a folder
mounted at `/out`, the container copies back `gui-check/` (per file: `<name>.png` screenshot, `<name>.gui.json`
cells as the GUI shows them, `<name>.gui.log`, plus `<name>.network.png` and `<name>.wbs.png` screenshots of the
GUI's other views next to `<name>.librelib-<view>.png` from `librelib render`; for files with resources also
`.resources.png`, `.rbs.png`, `.resource-usage.png`, `.task-usage.png` and `.histogram.png`, M6) and `test-report/` (the HTML test report). The image has
`xvfb xauth libxtst6 libxi6 libxrender1` for this.

## Notes

- The `.deb` installs to `/opt/projectlibre` (jar `lib/app/projectlibre-1.9.8.jar`, launcher `bin/ProjectLibre`,
  bundled runtime `lib/runtime`); nothing is put on `PATH`. The locator finds it as a known location.
- The package's post-install script calls `xdg-desktop-menu`, which fails in a bare container. The Dockerfile
  creates the menu directories first. Desktop systems already have them.
