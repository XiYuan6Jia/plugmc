"""Offline QA fixture log assertions. Never reads real player files."""
import re
import sys
from pathlib import Path


def validate(log, rounds, count, observer="LanternTest"):
    if re.search(r"/ERROR\]|Exception|kicked for floating", log):
        raise ValueError("unexpected server failure")
    events = re.findall(r"ARCTEST END \d+ \[([0-9, ]+)\]", log)
    if len(events) != rounds:
        raise ValueError(f"expected {rounds} rounds, saw {len(events)}")
    for event in events:
        ranks = [int(value) for value in event.split(", ")]
        if len(ranks) != count or 1 not in ranks:
            raise ValueError(f"bad ranks {ranks}")
    before = {}
    restored = set()
    seen = set()
    for name, world, active, data in re.findall(r"ARCTEST (\w+) (\w+) (true|false) (.+)", log):
        if active == "true":
            if name == observer or world != "arcade_pillars" or "coins=0 luck=false" not in data:
                raise ValueError("leaked survival state or observer in instance")
            seen.add(name)
            restored.discard(name)
        elif "luck=true" in data:
            state = (world, data.split(" hp=")[0])
            if before.setdefault(name, state) != state:
                raise ValueError("profile changed after round for " + name)
            restored.add(name)
    if len(seen) != count or not seen <= restored or observer not in restored:
        raise ValueError(f"incomplete comparisons, players={len(seen)}, restored={len(restored)}")
    final = [line for line in log.splitlines() if "维度自检" in line][-1]
    if "arcade_pillars" in final or "待恢复 0 · 房间 0" not in final:
        raise ValueError("stale world, recovery or room")
    print(f"OK: {rounds} results, {count} players restored, observer stable, world unloaded")


if __name__ == "__main__":
    validate(Path(sys.argv[1]).read_text(encoding="utf8"), int(sys.argv[2]), int(sys.argv[3]))
