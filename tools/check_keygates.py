"""Gate check (K6, static half): every `new KeyMapping(` under mods/*/src/main/java must be registered through CastleKeys.

A file with a `new KeyMapping(` is a finding unless it also calls `CastleKeys.register(` or `CastleKeys.registerMenu(`
(the client API in dev.movingcastle.castlelib.keys.client). Copies of a module (`*-p2`, `*-p6`, `*-int`, `*-looktool`,
`*-shoot`) and build output are skipped. Exit code 1 on findings.

Run from anywhere: python -I mods/castle-lib/tools/check_keygates.py
"""
import re
import sys
from pathlib import Path

MODS = Path(__file__).resolve().parents[2]
SKIP_SUFFIXES = ("-p2", "-p6", "-int", "-looktool", "-shoot")
NEW_KEY = re.compile(r"new\s+KeyMapping\s*\(")
GATED = re.compile(r"CastleKeys\s*\.\s*register(Menu)?\s*\(")


def main() -> int:
    findings = []
    for mod in sorted(p for p in MODS.iterdir() if p.is_dir()):
        if mod.name.endswith(SKIP_SUFFIXES):
            continue
        src = mod / "src" / "main" / "java"
        if not src.is_dir():
            continue
        for f in sorted(src.rglob("*.java")):
            if "build" in f.relative_to(mod).parts:
                continue
            text = f.read_text(encoding="utf-8", errors="replace")
            if NEW_KEY.search(text) and not GATED.search(text):
                findings.append(f.relative_to(MODS.parent).as_posix())
    if findings:
        print("Key mappings not registered through CastleKeys:")
        for f in findings:
            print("  " + f)
        return 1
    print("All new KeyMapping( sites are registered through CastleKeys.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
