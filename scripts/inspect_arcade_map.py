"""Read-only review of a map zip. pip install nbtlib. No extraction, imports or commands."""
import argparse
import collections
import gzip
import hashlib
import io
import json
import re
import zipfile
from pathlib import Path

import nbtlib

RULES = {
    "players": r"@a\b",
    "entities": r"@e\b",
    "kill": r"\bkill\b",
    "profile": r"\b(clear|xp|experience|effect|attribute|advancement|spawnpoint|gamemode|damage)\b",
    "automatic": r"\b(schedule|tick|reload)\b",
    "rules": r"\b(gamerule|difficulty|setworldspawn|time set|weather)\b",
    "border": r"\bworldborder\b",
    "dimension": r"\bin [\w.-]+:[\w./-]+|minecraft:(overworld|the_nether|the_end)",
    "force_load": r"\bforceload\b",
    "storage": r"\bstorage\b",
    "score": r"\b(scoreboard|team)\b",
    "broadcast": r"\b(bossbar|say|tellraw|title|playsound)\b",
    "coordinates": r"\b(tp|teleport|positioned|fill|setblock|place|clone)\b",
    "reset": r"(?:/|:)(?:init|reset|load|clear)(?:[ _./]|$)",
    "command": r"command_block|run_command",
}
PATTERNS = {k: re.compile(v, re.I) for k, v in RULES.items()}
MAX_SIZE = 48 * 1024 * 1024


def inspect(path, version, players, resource, mods):
    hits, errors, hooks, packs, blocks, namespaces = [], [], [], [], [], set()
    counts = collections.Counter()

    def line(file, where, value):
        if not value or value.lstrip().startswith("#"):
            return
        matched = [k for k, rx in PATTERNS.items() if rx.search(value)]
        if matched:
            hits.append([file, where, matched])
            counts.update(matched)
        namespaces.update(re.findall(r"\bstorage\s+([\w.-]+:[\w./-]+)", value))

    def scan(node, name, key="$"):
        if isinstance(node, dict):
            if str(node.get("id", "")).endswith(("command_block", "command_block_minecart")) or "Command" in node:
                blocks.append([name, key, str(node.get("Command", ""))[:4096]])
            for k, v in node.items():
                scan(v, name, key + "." + k)
        elif isinstance(node, (list, nbtlib.List)):
            for i, item in enumerate(node):
                scan(item, name, f"{key}[{i}]")
        elif isinstance(node, (str, nbtlib.String)):
            line(name, key, str(node))

    kinds = collections.Counter()
    with zipfile.ZipFile(path) as archive:
        entries = [e for e in archive.infolist() if not e.is_dir()]
        if sum(e.file_size for e in entries) > 512 * 1024**2:
            raise ValueError("archive too large")
        for entry in entries:
            name = entry.filename
            suffix = Path(name).suffix
            kinds[suffix] += 1
            try:
                if entry.file_size > MAX_SIZE or ".." in name.split("/") or name.startswith("/"):
                    raise ValueError("unsafe entry")
                raw = archive.read(entry)
                if suffix in (".nbt", ".dat"):
                    if raw[:2] == b"\x1f\x8b":
                        with gzip.GzipFile(fileobj=io.BytesIO(raw)) as stream:
                            raw = stream.read(MAX_SIZE + 1)
                    if len(raw) > MAX_SIZE:
                        raise ValueError("oversized NBT")
                    scan(nbtlib.File.parse(io.BytesIO(raw)), name)
                elif suffix == ".mcfunction":
                    for no, value in enumerate(raw.decode("utf-8-sig").splitlines(), 1):
                        line(name, no, value)
                elif suffix in (".json", ".mcmeta"):
                    obj = json.loads(raw.decode("utf-8-sig"))
                    if name.endswith("/pack.mcmeta"):
                        packs.append([name, obj.get("pack")])
                    if re.search(r"/tags/functions?/(load|tick).json$", name):
                        hooks.append([name, obj.get("values")])
                    scan(obj, name)
                elif suffix not in (".png", ".md", ".lock", ".txt", ""):
                    # Region chunks and nested archives require a separate review.
                    errors.append([name, "unsupported format"])
            except Exception as ex:
                errors.append([name, str(ex)[:200]])
    return dict(name=path.name, version=version, players=players, resource_pack=resource, mods=mods,
                sha256=hashlib.sha256(path.read_bytes()).hexdigest(), files=kinds, packs=packs,
                datapacks=sum("/datapacks/" in name for name, _ in packs), hooks=hooks,
                storage=sorted(namespaces), command_blocks=blocks, counts=counts, errors=errors,
                verdict="BLOCK" if hits or errors or hooks or blocks else "MANUAL_REVIEW", locations=hits)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path)
    parser.add_argument("report", type=Path)
    for option in ("version", "players", "resource", "mods"):
        parser.add_argument("--" + option, default="verify manually")
    args = parser.parse_args()
    result = inspect(args.archive, args.version, args.players, args.resource, args.mods)
    args.report.write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf8")
    print(result["verdict"], result["counts"], "command blocks", len(result["command_blocks"]),
          "errors", len(result["errors"]), "hooks", result["hooks"])
