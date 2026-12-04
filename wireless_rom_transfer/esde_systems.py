"""Read which file extensions ES-DE treats as games for each system."""
import xml.etree.ElementTree as ET
from dataclasses import dataclass
from pathlib import Path


@dataclass(frozen=True)
class System:
    name: str
    fullname: str
    extensions: frozenset[str]


def load_systems(*systems_files: Path) -> dict[str, System]:
    """Load es_systems.xml files in order; a later file replaces a system of the same name."""
    systems: dict[str, System] = {}
    for systems_file in systems_files:
        if not systems_file.is_file():
            continue
        for node in ET.parse(systems_file).getroot().iter("system"):
            name = (node.findtext("name") or "").strip()
            if not name:
                continue
            extensions = frozenset(
                ext.lower() for ext in (node.findtext("extension") or "").split()
            )
            systems[name] = System(name, (node.findtext("fullname") or name).strip(), extensions)
    return systems
