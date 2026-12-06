"""librelib POC command line.

    uv run poc.py build lab1_bsms.yaml -o out/BSMS_lab1.pod
    uv run poc.py show out/BSMS_lab1.pod [--json]
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

import yaml

from librelib_poc import builder, engine, inspect


def main(argv: list[str] | None = None) -> int:
    sys.stdout.reconfigure(encoding="utf-8")
    parser = argparse.ArgumentParser(prog="poc", description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--verbose", action="store_true", help="show ProjectLibre's own console output")
    sub = parser.add_subparsers(dest="cmd", required=True)

    p_build = sub.add_parser("build", help="create a .pod from a YAML spec")
    p_build.add_argument("spec", type=Path)
    p_build.add_argument("-o", "--output", type=Path, required=True)

    p_show = sub.add_parser("show", help="print the schedule computed by ProjectLibre")
    p_show.add_argument("pod", type=Path)
    p_show.add_argument("--json", action="store_true", help="machine-readable output")

    args = parser.parse_args(argv)
    engine.start(verbose=args.verbose)

    if args.cmd == "build":
        spec = yaml.safe_load(args.spec.read_text(encoding="utf-8"))
        project = builder.build(spec)
        out = engine.save_project(project, args.output)
        # Re-open the saved file through ProjectLibre's reader to prove it round-trips.
        inspect.print_report(inspect.summarize(engine.open_project(out)))
        print(f"\nSaved {out} ({out.stat().st_size} bytes)")
    elif args.cmd == "show":
        data = inspect.summarize(engine.open_project(args.pod))
        if args.json:
            print(json.dumps(data, ensure_ascii=False, indent=2))
        else:
            inspect.print_report(data)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
