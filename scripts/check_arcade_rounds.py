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
    # The setup probe may add another collectible before the first entry.
    start = log.find("快照完成")
    for name, world, data in re.findall(r"ARCTEST (\w+) (\w+) false (.+)", log[:start]):
        before[name] = (world, data.split(" hp=")[0])
    for name, world, active, data in re.findall(r"ARCTEST (\w+) (\w+) (true|false) (-?\d+,-?\d+,-?\d+ .+)", log[start:]):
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
    profiles = re.findall(r"ARCTEST profile (\w+) (.+)", log)
    if profiles:
        outside = {row for name, row in profiles if name == observer}
        if len(outside) != 1:
            raise ValueError("observer progress, death point or spawn changed")
        participant = [row for name, row in profiles if name == "ArcA"]
        if len(participant) < 2 * rounds + 1:
            raise ValueError("missing participant progression snapshots")
        active_rows = [row for row in participant if row.endswith("pdc=[]")]
        restored_rows = [row for row in participant if "flower_card" in row and "suihua_tongbao" in row]
        if len(active_rows) < rounds or len(restored_rows) < rounds + 1 or len(set(restored_rows[-rounds:])) != 1:
            raise ValueError("PDC snapshots disagree")
        if len({row.split(" pdc=")[0] for row in participant}) != 1:
            raise ValueError("advancements, death point or spawn changed during game")
        if not any("ARCTEST reset AIR" in line for line in log.splitlines()):
            raise ValueError("arena edit survived reload")
        if len(re.findall(fr"ARCTEST world=arcade_pillars entities={count} players={count}", log)) != rounds:
            raise ValueError("unexpected entities or players")
        if "ARCTEST build allowed true" not in log or "ARCTEST mine allowed true drops=false" not in log:
            raise ValueError("block protection regression")
        for op in ("shop", "auction", "bank", "trade", "deathpoint", "cloudmachine", "tpa"):
            if f"ARCTEST cmd {op} cancel=true" not in log:
                raise ValueError("missing restriction: " + op)
    final = [line for line in log.splitlines() if "维度自检" in line][-1]
    if "arcade_pillars" in final or "待恢复 0 · 房间 0" not in final:
        raise ValueError("stale world, recovery or room")
    print(f"OK: {rounds} results, {count} players restored, observer stable, world unloaded")


if __name__ == "__main__":
    validate(Path(sys.argv[1]).read_text(encoding="utf8"), int(sys.argv[2]), int(sys.argv[3]))
