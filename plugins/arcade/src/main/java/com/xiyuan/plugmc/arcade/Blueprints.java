package com.xiyuan.plugmc.arcade;

import java.util.*;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.inventory.ItemStack;
import net.kyori.adventure.text.Component;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.Material.*;

import org.bukkit.block.data.BlockData;
import java.nio.file.*;
import java.io.IOException;

final class Blueprints {
	static final Map<Character,String> PALETTE = Map.ofEntries(
		Map.entry('Q',"quartz_block"), Map.entry('C',"prismarine_bricks"), Map.entry('G',"gold_block"),
		Map.entry('R',"red_concrete"), Map.entry('W',"oak_planks"), Map.entry('B',"bookshelf"),
		Map.entry('S',"stone_bricks"), Map.entry('I',"iron_block"), Map.entry('L',"sea_lantern"),
		Map.entry('M',"moss_block"), Map.entry('Y',"yellow_concrete"), Map.entry('T',"green_wool"),
		Map.entry('A',"light_blue_stained_glass"), Map.entry('K',"black_concrete"), Map.entry('P',"pink_wool"),
		Map.entry('H',"oak_stairs[facing=north]"), Map.entry('U',"oak_slab[type=bottom]"));
	record Cell(int x,int y,int z) {}
	record Plan(String id,String name,String theme,int level,int watch,int build,Map<Cell,BlockData> cells,Map<Material,Integer> kit) {
		int radius() { return level+1; }
	}
	static List<Plan> load(Arcade a) throws IOException {
		Path file=a.getDataFolder().toPath().resolve("blueprints.txt");
		if (Files.notExists(file)) a.saveResource("blueprints.txt",false);
		List<Plan> plans=new ArrayList<>();
		Set<String> ids=new HashSet<>();
		for (String raw : Files.readAllLines(file)) {
			if (raw.isBlank() || raw.strip().startsWith("#")) continue;
			String[] f=raw.strip().split("\\s+");
			int d=Integer.parseInt(f[3]), seconds=Integer.parseInt(f[4]), time=Integer.parseInt(f[5]);
			int width=0,depth=0;
			for (int y=6;y<f.length;y++) {
				String[] lines=f[y].split("/");
				depth=Math.max(depth,lines.length);
				for (String line:lines) width=Math.max(width,line.length());
			}
			Map<Cell,BlockData> cells=new LinkedHashMap<>();
			Map<Material,Integer> kit=new LinkedHashMap<>();
			for (int y=6;y<f.length;y++) {
				String[] lines=f[y].split("/");
				for (int z=0;z<lines.length;z++) for (int x=0;x<lines[z].length();x++) {
					char code=lines[z].charAt(x);
					if (code=='.') continue;
					var data=Bukkit.createBlockData("minecraft:"+Objects.requireNonNull(PALETTE.get(code),f[0]));
					cells.put(new Cell(x-width/2,y-6,z-depth/2),data);
					kit.merge(data.getMaterial(),1,Integer::sum);
				}
			}
			if (!ids.add(f[0]) || cells.isEmpty() || d<1 || d>4 || Math.max(Math.max(width,depth),f.length-6)>2*d+3 ||
					kit.values().stream().mapToInt(i->(i+63)/64).sum()>7 || seconds<3 || seconds>60 || time<5 || time>240)
				throw new IOException("无效题目 "+f[0]);
			plans.add(new Plan(f[0],f[1],f[2],d,seconds,time,cells,kit));
		}
		if (plans.isEmpty()) throw new IOException("空题库");
		return List.copyOf(plans);
	}
}
