# librelib documentation index

Registry of all markdown documents in this repository. Keep it current (see `working-rules.md`).

| Document | What it is |
|---|---|
| [usage.md](usage.md) | **Usage guide**: setup, the build → check → show → render loop, lab-by-lab commands (Labs 1–6), spec and change-set reference, diagrams, error messages and fixes, ProjectLibre behaviours |
| [working-rules.md](working-rules.md) | Rules for working on the repo: docs registry, Java/Gradle tooling, Windows + Linux, engine verification |
| [decisions.md](decisions.md) | Decision log (D1…): what was decided and why, including superseded decisions |
| [architecture.md](architecture.md) | Design: Java CLI + library, bootstrap, engine, spec format, inspection, diagrams, CLI, testing |
| [plan.md](plan.md) | Implementation plan: milestones M0–M8 with acceptance criteria, order and risks |
| [research/feasibility.md](research/feasibility.md) | `.pod` format, options evaluated, verified facts, gotchas, diagram/Linux/language addendum |
| [research/lab-requirements.md](research/lab-requirements.md) | Lab-by-lab feature and diagram inventory mapped to milestones; out-of-scope list |
| [../examples/README.md](../examples/README.md) | Runnable example specs (Lab 1, Saturday calendar, Lab 2, Lab 3) and change sets (Lab 1 → 2, Lab 2 → 3, Lab 3 → 4 with its over-allocation and two fixes, Lab 3 → 5 tracking with and without a real pause), with the commands to build, show, check, render, apply and dump |
| [../README.md](../README.md) | Front page: what librelib is, what it covers, install, commands, where the docs are |
| [../CLAUDE.md](../CLAUDE.md) | Notes for Claude Code sessions working on the repo: where the docs and rules are, build and check commands |
| [../.claude/skills/librelib/SKILL.md](../.claude/skills/librelib/SKILL.md) | Claude Code skill for using librelib (build, apply, check, show, render); copy into another project to use it there |
| [../docker/linux-test/README.md](../docker/linux-test/README.md) | Linux test container: how to run the suite and `doctor` with the official `.deb`; verified install paths |
| [../references/poc/README.md](../references/poc/README.md) | Python prototype: builds the Lab 1 (BSMS) `.pod` from YAML, inspects any `.pod`, diagram spike |
