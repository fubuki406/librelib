# Working rules

Instructions for anyone (human or AI agent) working on this repository.

## Documentation
- All project documentation lives in `docs/`. **Every markdown document must be registered in
  `docs/INDEX.md`** with a one-line description. Update the index whenever you add, rename or remove a doc.
- Write instructions and decisions down: decisions go to `docs/decisions.md` (one row each; superseded rows stay,
  marked `superseded by Dn`), and how-tos to the relevant doc. The docs are the source of truth for future sessions.

## Tooling
- **Java 21** (Temurin JDK) + **Gradle** via the committed wrapper (`./gradlew`, `gradlew.bat`). Do not require a
  system Gradle.
- Dependencies are declared in `build.gradle.kts` at their **latest release** (check Maven Central when adding).
- The ProjectLibre jar is `compileOnly` and loaded at runtime from the user's installation. Never commit or
  redistribute it.
- The Python prototype in `references/poc` keeps its own rules: uv, dependencies only via `uv add`.

## Build and test commands
- `./gradlew test` (Windows: `gradlew.bat test`): unit + engine tests. `-PskipEngine` runs unit tests only.
  `-PprojectlibreJar=<jar>` overrides ProjectLibre discovery for the build.
- `./gradlew installDist` → `build/install/librelib/bin/librelib` (`.bat` on Windows). Try `librelib doctor`.
- Engine tests are annotated `@EngineTest` (tag `engine`, skipped when ProjectLibre is missing). A test that
  writes a `.pod` re-opens it with `NewJvm.reopen(file)` (fresh JVM through the real launcher path, returns the
  `show --format json` snapshot).
- `librelib schema` is generated from the spec records: a new spec field needs a description in
  `SchemaExporter.FIELDS` (`SchemaExporterTest` fails otherwise), and every example must pass the schema.
- Golden snapshots: `src/test/resources/expected/<name>.json`, compared by `Snapshots.assertMatches`. After an
  intended change in output run `./gradlew test -PupdateSnapshots` and review the diff before committing.
- Every example in `examples/` must be built by an engine test (and parsed by `SpecIOTest`), so the examples stay
  correct. A change set (`*_changes.yaml`) must be applied by an engine test (`ApplyEngineTest`) and parsed by
  `SpecIOTest`; engine tests of `apply` also assert that the session equals the re-opened file (D48).
- Try a change set or a dump: `librelib apply out/lab1.pod examples/lab2_changes.yaml -o out/lab2b.pod`
  (`--dry-run` checks only; without `-o` the file is replaced and kept as `.pod.bak`), and
  `librelib dump some.pod -o out/some.yaml` (inputs only; `librelib build` it again).
- Lab 4 analysis: `librelib show FILE.pod --critical`, `--usage [--by week]`, `--task-usage`; `librelib render FILE.pod
  --view resource-chart|resource-usage|task-usage` (`examples/README.md`).
- Try a spec: `librelib build examples/lab2.yaml -o out/lab2.pod`, then `librelib show out/lab2.pod` and
  `librelib check out/lab2.pod` (lab rules), and draw it: `librelib render out/lab2.pod -o out/gantt.png`
  (`--view network|wbs`, `--width 950` for report pages; `examples/README.md`).
- Rendering changes: look at the images `RenderEngineTest` leaves in `build/render-check/`, and in the Linux GUI
  check compare `gui-<name>.librelib-<view>.png` with the GUI's screenshots (`gui-<name>.png`, `.network.png`,
  `.wbs.png`; for files with resources also `.resources.png`, `.rbs.png`, `.resource-usage.png`, `.task-usage.png`,
  `.histogram.png`). Text assertions on rendered dates must allow U+202F before AM/PM (JDK 20+).
- Linux: `docker/linux-test/README.md`.

## Git
- The repository is `main` (D64). `vendor/` is not in git (re-clone it, `CLAUDE.md`); build outputs, `/out/` and
  `*.pod.bak` are ignored. Commit only what the user asked for; never commit the ProjectLibre jar.
- `references/` holds personal lab reports: keep them out of public remotes.

## Platforms
- Everything must work on **Windows and Linux**. Keep OS-specific logic (path discovery) in Java, not in launcher
  scripts. Use `Path` APIs only, and never hard-code `\` or `/`.
- Run the suite in `docker/linux-test` before closing a milestone.

## ProjectLibre engine
- ProjectLibre 1.9.x must be installed. Override discovery with `LIBRELIB_PROJECTLIBRE_HOME` or `--projectlibre`.
- Never change the mandatory runtime settings (headless, UTC, en_US, UTF-8; `docs/decisions.md` D4).
- Any code that writes `.pod` files must be verified by re-opening the output **in a new JVM**, and at least once per
  milestone by opening it in the ProjectLibre GUI. The GUI check is automated: `GuiMatchTest`, run in the Linux
  container with `-PguiCheck` (docker/linux-test/README.md). Add new examples to it and look at the screenshots
  it leaves in `gui-check/`.
- `vendor/projectlibre-src` is a read-only clone of the ProjectLibre source for reference.
  `references/` holds the user's lab materials and the prototype.
