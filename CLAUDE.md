# librelib: notes for Claude Code

librelib creates, edits, inspects and draws ProjectLibre `.pod` files without the GUI (Java 21 + Gradle CLI on top of
ProjectLibre's own classes).

- **Start with `docs/INDEX.md`**: every doc is registered there. Rules for working on the repo: `docs/working-rules.md`.
  Decisions go to `docs/decisions.md` (one row each, next free `D` number); register every new markdown doc in the index.
- **Using librelib** (building lab files, change sets, reports, diagrams): `docs/usage.md`, runnable `examples/`, and
  `librelib schema` for the spec's JSON Schema. The skill `.claude/skills/librelib/SKILL.md` sums it up.
- Build and test: `./gradlew installDist test` (Windows `gradlew.bat`); `-PskipEngine` for unit tests only;
  `-PupdateSnapshots` after an intended output change (review the diff). Launcher: `build/install/librelib/bin/librelib`.
- On the maintainer's Windows machine `JAVA_HOME` is not set: `export JAVA_HOME="/c/Program Files/Eclipse Adoptium/jdk-21.0.13.10002-hotspot"`
  in Git Bash first.
- Every engine change is verified by re-opening output in a **new JVM**; every milestone also by the Linux container
  with the automated GUI check (`docker/linux-test/README.md`, `-PguiCheck`). Run these checks yourself and look at the
  screenshots; do not hand GUI checks to the user.
- Never commit or redistribute the ProjectLibre jar. `vendor/projectlibre-src` (not in git) is a read-only reference
  clone of ProjectLibre's source: `git clone https://git.code.sf.net/p/projectlibre/code vendor/projectlibre-src`.
