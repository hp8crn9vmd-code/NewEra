#!/usr/bin/env python3
"""Every link between the documents of this repository leads somewhere, every document can be found, and every version
with notes stands in the changelog.

Run from anywhere: python3 tools/qa/check_docs.py
"""
import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
LINK = re.compile(r'\]\(([^)\s#]+)(#[^)\s]*)?(?:\s+"[^"]*")?\)')
# This page is read in the archive for authors, where both files lie side by side.
ELSEWHERE = {("sdk/desktop-panel-v1/KIT-README.md", "STARTER.md")}


def anchors(page: pathlib.Path) -> set:
    """The names GitHub gives to headings."""
    found = set()
    for title in re.findall(r"^#+\s+(.+?)\s*$", page.read_text(encoding="utf-8"), re.M):
        title = re.sub(r"\[([^\]]*)\]\([^)]*\)", r"\1", title).lower()
        found.add(re.sub(r"[^\w\- ]", "", title).replace(" ", "-"))
    return found


def main() -> int:
    names = subprocess.check_output(["git", "ls-files", "-co", "--exclude-standard", "*.md"], cwd=ROOT, text=True).splitlines()
    pages = [ROOT / name for name in names if (ROOT / name).exists()]
    wrong, seen = [], set()
    for page in pages:
        name = page.relative_to(ROOT).as_posix()
        for target, anchor in LINK.findall(page.read_text(encoding="utf-8")):
            if re.match(r"[a-z]+:", target) or (name, target) in ELSEWHERE:
                continue
            path = (page.parent / target).resolve()
            seen.add(path)
            if not path.exists():
                wrong.append(f"{name}: {target} does not exist")
            elif anchor and path.suffix == ".md" and anchor[1:] not in anchors(path):
                wrong.append(f"{name}: {target} has no heading {anchor}")
    index = ROOT / "docs/README.md"
    for page in sorted((ROOT / "docs").glob("*.md")) + sorted((ROOT / "docs/history").glob("*.md")):
        if page != index and page not in seen:
            wrong.append(f"{page.relative_to(ROOT).as_posix()}: no page leads to it")
    for page in sorted((ROOT / "docs/release-notes").glob("*.md")):
        if page not in seen:
            wrong.append(f"CHANGELOG.md: {page.stem} is missing")
    print("\n".join(wrong) or f"{len(pages)} pages, every link leads somewhere")
    return 1 if wrong else 0


if __name__ == "__main__":
    sys.exit(main())
