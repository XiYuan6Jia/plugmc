"""Validate the offline Paper fixture log after staging the Multiverse configs."""
import re
import sys
from pathlib import Path


def check(log: str):
    if re.search(r"/ERROR\]|Exception|Adjusting\.\.\.|Created a default group", log):
        raise ValueError("unexpected migration, spawn adjustment or exception")
    for marker in ("Enabling Multiverse-Core", "Enabling Multiverse-Inventories",
                   "分组与隔离监听正常", "卸载空副本"):
        if marker not in log:
            raise ValueError(marker)
    for world in ("world", "world_nether", "world_the_end", "world_plugmc_mega", "hub"):
        if not re.search(rf"pos={world}/[^\n]*\n(?:(?!pos=).)*?Found 17 matching item(?:(?!pos=).)*?has 22 experience levels",
                         log, re.DOTALL):
            raise ValueError(f"inventory or experience not confirmed in {world}")
    states = ["arcade_pillars" in line for line in log.splitlines() if "维度自检 ·" in line and "已加载 [" in line]
    if states[-4:] != [True, False, True, False]:
        raise ValueError(f"load/unload regression {states}")
    print("OK: retained inventory/XP in five worlds and cycled two empty instances")


if __name__ == "__main__":
    text = Path(sys.argv[1]).read_text(encoding="utf-8")
    check(text)
    if "--cloud" in sys.argv:
        for item in ("pos=cloudmachine_ws_", "Found 9 matching", "pos=cloudmachine_archive_", "Found 11 matching"):
            if item not in text:
                raise ValueError("missing cloud fixture " + item)
        if text.count("Found 17 matching") < 7 or text.count("has 22 experience levels") < 7:
            raise ValueError("missing survival state after workshop exit/reconnect")
        print("OK: legacy workshop, reconnect and read-only archive")
