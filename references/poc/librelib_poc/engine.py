"""Bridge to ProjectLibre's own Java engine via JPype.

ProjectLibre's native .pod format is a Java object stream of its internal model,
so the only reliable writer/reader is ProjectLibre itself. We load the installed
ProjectLibre jar into an in-process JVM (the one bundled with ProjectLibre) and
drive its model classes headlessly.

Important JVM settings (see docs/research/pod-format.md):
  * java.awt.headless=true  - no GUI.
  * user.timezone=UTC       - ProjectLibre keeps all times as GMT-based millis;
                              with a non-UTC zone calendar exceptions are misapplied.
  * user.language/country   - en_US so that text parsing/formatting ("2d",
                              "3SS+2d", "550/h") is stable regardless of OS locale.
"""

from __future__ import annotations

import datetime as dt
import glob
import os
from pathlib import Path

import jpype
import jpype.imports  # noqa: F401  (enables `from com.projectlibre1 ... import ...`)

DEFAULT_HOMES = [
    r"C:\Program Files\ProjectLibre",
    r"C:\Program Files (x86)\ProjectLibre",
    "/opt/projectlibre",
    "/usr/share/projectlibre",
    "/Applications/ProjectLibre.app/Contents",
]


def find_projectlibre() -> tuple[str, str]:
    """Return (jar_path, jvm_path) of the installed ProjectLibre."""
    homes = [os.environ["LIBRELIB_PROJECTLIBRE_HOME"]] if "LIBRELIB_PROJECTLIBRE_HOME" in os.environ else DEFAULT_HOMES
    for home in homes:
        jars = sorted(glob.glob(os.path.join(home, "**", "projectlibre*.jar"), recursive=True))
        if not jars:
            continue
        jvms = glob.glob(os.path.join(home, "runtime", "bin", "server", "jvm.dll")) + glob.glob(
            os.path.join(home, "**", "libjvm.*"), recursive=True
        )
        jvm = jvms[0] if jvms else jpype.getDefaultJVMPath()
        return jars[-1], jvm
    raise RuntimeError(
        "ProjectLibre installation not found. Install ProjectLibre or set LIBRELIB_PROJECTLIBRE_HOME."
    )


_started = False


def start(verbose: bool = False) -> None:
    """Start the JVM once per process (a JVM cannot be restarted)."""
    global _started
    if _started:
        return
    jar, jvm = find_projectlibre()
    jpype.startJVM(
        jvm,
        "-Djava.awt.headless=true",
        "-Dfile.encoding=UTF-8",
        "-Duser.timezone=UTC",
        "-Duser.language=en",
        "-Duser.country=US",
        classpath=[jar],
    )
    _started = True
    if not verbose:
        _silence_java()


def _silence_java() -> None:
    """ProjectLibre is very chatty on System.out and java.util.logging."""
    from java.io import OutputStream, PrintStream
    from java.lang import System
    from java.util.logging import LogManager

    null = PrintStream(OutputStream.nullOutputStream())
    System.setOut(null)
    System.setErr(null)
    LogManager.getLogManager().reset()


# ---------------------------------------------------------------- helpers

def field(name: str):
    """ProjectLibre field by short id, e.g. field('duration') -> Field.duration."""
    from com.projectlibre1.configuration import FieldDictionary

    f = FieldDictionary.getInstance().getFieldFromId("Field." + name)
    if f is None:
        raise KeyError(f"Unknown ProjectLibre field: Field.{name}")
    return f


def to_millis(value: dt.datetime | dt.date) -> int:
    """Wall-clock date/time -> ProjectLibre millis (times are stored as GMT)."""
    if not isinstance(value, dt.datetime):
        value = dt.datetime(value.year, value.month, value.day)
    return int(value.replace(tzinfo=dt.timezone.utc).timestamp() * 1000)


def from_millis(ms: int) -> dt.datetime:
    return dt.datetime.fromtimestamp(int(ms) / 1000, tz=dt.timezone.utc).replace(tzinfo=None)


# ---------------------------------------------------------------- documents

def new_project(name: str):
    """Create an empty local project the same way the GUI's File > New does."""
    from com.projectlibre1.pm.resource import ResourcePoolFactory
    from com.projectlibre1.pm.task import Project
    from com.projectlibre1.undo import DataFactoryUndoController

    undo = DataFactoryUndoController()
    pool = ResourcePoolFactory.getInstance().createResourcePool(name, undo)
    pool.setLocal(True)
    project = Project.createProject(pool, undo)
    undo.setDataFactory(project)
    project.setName(name)
    project.setLocal(True)
    project.setMaster(True)  # resources are only serialized for master projects
    project.setInitialized(True)
    project.getTaskOutline().setDataFactory(project)
    # The GUI keeps 50 blank "void" spreadsheet rows at the end of the outline and
    # re-adds them after every edit. Tasks appended by the API would land *after*
    # those rows (the GUI then shows them far below empty lines), so disable them.
    hierarchy = project.getTaskOutline().getHierarchy()
    hierarchy.setNbEndVoidNodes(0)
    hierarchy.cleanVoidChildren()
    return project


def open_project(path: str | Path):
    """Load a native .pod through ProjectLibre's own reader."""
    from com.projectlibre1.exchange import LocalFileImporter
    from com.projectlibre1.pm.task import ProjectFactory

    importer = LocalFileImporter()
    importer.setFileName(str(Path(path).resolve()))
    importer.setProjectFactory(ProjectFactory.getInstance())
    importer.importFile()
    project = importer.getProject()
    if project is None:
        raise RuntimeError(f"ProjectLibre could not read {path} (binary part unreadable)")
    project.setLocal(True)
    project.setMaster(True)
    return project


def save_project(project, path: str | Path) -> Path:
    """Write a native .pod (Java object stream + embedded MS Project XML copy)."""
    from com.projectlibre1.exchange import LocalFileImporter

    path = Path(path).resolve()
    path.parent.mkdir(parents=True, exist_ok=True)
    project.setFileName(str(path))
    project.setLocal(True)
    project.setMaster(True)
    # Blank placeholder rows are a GUI concern; the GUI recreates them on load.
    project.getTaskOutline().getHierarchy().cleanVoidChildren()
    exporter = LocalFileImporter()
    exporter.setFileName(str(path))
    exporter.setProject(project)
    exporter.exportFile()
    return path


def iter_tasks(project):
    it = project.getTaskOutlineIterator()
    while it.hasNext():
        yield it.next()
