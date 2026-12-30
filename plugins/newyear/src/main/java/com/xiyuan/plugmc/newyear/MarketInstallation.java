package com.xiyuan.plugmc.newyear;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.bukkit.Material.*;

final class MarketInstallation {
	private static final String TAG = "plugmc_newyear_plaque";
	private static final int FLOOR = 64;
	private final Path snapshot;

	MarketInstallation(Path dir) {
		snapshot = dir.resolve("market.tsv");
	}

	boolean active() {
		return Files.isRegularFile(snapshot);
	}

	private boolean replaceable(Block b, int height) {
		Material m = b.getType();
		if (height == 0) return m == SMOOTH_QUARTZ || m == POLISHED_ANDESITE || m == SEA_LANTERN;
		if (height == 11) return m == SMOOTH_QUARTZ || m == GLASS || m == AIR;
		return m == AIR || (Math.abs(b.getX()) == 12 && Math.abs(b.getZ()) == 12
			&& (m == QUARTZ_PILLAR || m == SEA_LANTERN || m == LANTERN));
	}

	String run(World world, String action) throws IOException {
		if (world == null) return "主城未加载";
		if (action.equals("install") && !active()) {
			if (world.getBlockAt(0, FLOOR + 4, 0).getType() != SEA_LANTERN
				|| world.getBlockAt(0, FLOOR + 11, 0).getType() != GLASS)
				return "主城与预期蓝本不符，未改动";
			List<String> changes = new ArrayList<>();
			changes.add(world.getUID() + "\t" + world.getTime());
			int skipped = 0;
			for (var entry : new LanternMarket().blocks.entrySet()) {
				var pos = entry.getKey();
				Block block = world.getBlockAt(pos.x(), FLOOR + pos.h(), pos.z());
				String old = block.getBlockData().getAsString();
				String next = LanternMarket.data(entry.getValue()).getAsString();
				if (old.equals(next)) continue;
				if (!replaceable(block, pos.h())) {
					skipped++;
					continue;
				}
				changes.add(pos.x() + "\t" + block.getY() + "\t" + pos.z() + "\t" + old + "\t" + next);
			}
			if (skipped > 100) return "有 " + skipped + " 处与蓝本冲突，未改动";
			Files.createDirectories(snapshot.getParent());
			Path tmp = snapshot.resolveSibling("market.tmp");
			Files.write(tmp, changes);
			Files.move(tmp, snapshot);
		}
		if (!active()) return "灯市未布置";
		var lines = Files.readAllLines(snapshot);
		String[] header = lines.removeFirst().split("\t");
		if (!header[0].equals(world.getUID().toString())) return "主城世界已更换，保留快照";
		boolean undo = action.equals("remove");
		boolean apply = action.equals("install");
		int changed = 0, different = 0, shared = 0;
		for (String line : lines) {
			var fields = line.split("\t");
			Block b = world.getBlockAt(Integer.parseInt(fields[0]), Integer.parseInt(fields[1]), Integer.parseInt(fields[2]));
			String current = b.getBlockData().getAsString();
			// 第一版快照包含小游戏的北门连接路，原路已由小游戏复原时不再接管。
			if (b.getY() == FLOOR && Math.abs(b.getX()) <= 1 && b.getZ() <= -20
				&& current.equals(fields[3]) && b.getType() == SMOOTH_QUARTZ) {
				shared++;
				continue;
			}
			String target = fields[undo ? 3 : 4];
			if (current.equals(target)) continue;
			if ((undo || apply) && current.equals(fields[undo ? 4 : 3])) {
				b.setBlockData(Bukkit.createBlockData(target), false);
				changed++;
			} else {
				different++;
			}
		}
		if (undo || apply) {
			for (int x = -2; x <= 1; x++) {
				for (int z = -2; z <= 1; z++) {
					for (var entity : world.getChunkAt(x, z).getEntities()) {
						if (entity.getScoreboardTags().contains(TAG)) entity.remove();
					}
				}
			}
			if (apply) {
				world.setTime(14000);
				for (var p : new LanternMarket().plaques) plaque(world, p);
			} else {
				world.setTime(Long.parseLong(header[1]));
				Files.move(snapshot, snapshot.resolveSibling("restored-" + System.currentTimeMillis() + ".tsv"));
			}
		}
		return "岁华灯市 " + action + " · 记录 " + lines.size() + " · 改动 " + changed + " · 差异保留 " + different
			+ " · 北门原路 " + shared + " · 出生点 " + world.getBlockAt(0, 65, 8).getType()
			+ " · 天井 " + world.getBlockAt(0, 75, 0).getType();
	}

	private void plaque(World world, LanternMarket.Plaque p) {
		world.spawn(new org.bukkit.Location(world, p.x(), FLOOR + p.h(), p.z(), p.yaw(), 0), TextDisplay.class, sign -> {
			sign.addScoreboardTag(TAG);
			sign.text(Component.text(p.text(), TextColor.color(0xffdf74)));
			sign.setBrightness(new Display.Brightness(15, 15));
			sign.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
			sign.setShadowed(true);
			sign.setTransformation(new Transformation(new Vector3f(0, p.text().contains("\n") ? -.72f : 0, 0),
				new AxisAngle4f(), new Vector3f(p.scale()), new AxisAngle4f()));
		});
	}
}
