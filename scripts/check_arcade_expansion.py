"""Check three isolated Paper captures. No network calls or player-data edits."""
import re
import sys
from pathlib import Path


def validate(path):
    log = Path(path).read_text(encoding="utf8")
    if re.search(r"/ERROR\]|Exception|kicked for floating|副本保护", log):
        raise ValueError(f"{path}: server error")
    checks = [line for line in log.splitlines() if "维度自检" in line and "已启用" not in line]
    if not checks or "待恢复 0 · 房间 0" not in checks[-1] or "arcade_" in checks[-1]:
        raise ValueError(f"{path}: instance not released")
    profiles = re.findall(r"ARCTEST profile ArcA (.*)", log)
    if len(profiles) < 2 or profiles[0] != profiles[-1]:
        raise ValueError(f"{path}: profile mismatch")
    states = re.findall(r"ARCTEST ArcA (\w+ false .*?) hp=", log)
    if not states or states[0] != states[-1]:
        raise ValueError(f"{path}: inventory or experience mismatch")
    return log


if __name__ == "__main__":
    builders, stress, marathon = map(validate, sys.argv[1:])
    for log, markers in [
        (builders, ["correct=12, wrong=0, missing=0, extra=0", "ARCTEST END 1 [1]", "ARCTEST END 2 [1, 2]"]),
        (stress, ["actors=48 towers=12", "player=SPECTATOR", "ARCTEST END 1 [1, 1, 1, 1]", "ARCTEST END 2 [0]"]),
        (marathon, ["towers=1 candy=110", "wave=40 victory=true", "boss=4 "]),
    ]:
        for marker in markers:
            if marker not in log:
                raise ValueError("missing " + marker)
    print("OK: workshop, synthetic pressure, accelerated defence and session restoration")
