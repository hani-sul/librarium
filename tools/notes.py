"""Prints one version's part of CHANGELOG.md, for its release. Usage: python3 tools/notes.py 1.4"""
import pathlib
import re
import sys

version = sys.argv[1]
text = (pathlib.Path(__file__).parent.parent / "CHANGELOG.md").read_text(encoding="utf-8")
part = re.search(rf"^## {re.escape(version)}(?:\s[^\n]*)?\n(.*?)(?=^## |\Z)", text, re.M | re.S)
notes = part[1].strip() if part else ""
missing = [h for h in ("### العربية", "### English") if not re.search(rf"^{h}\n+- ", notes, re.M)]
if missing:
    sys.exit(f"::error::CHANGELOG.md has no notes for {version} under: {', '.join(missing)}")
print(notes)
