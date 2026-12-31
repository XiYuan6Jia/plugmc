package com.xiyuan.plugmc.hub;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.*;
import java.util.function.BooleanSupplier;

/** 不修改任何方块。按池子管理临时展示，区块卸载时整组撤下。 */
public final class KoiGarden implements Listener {
	private final HubPlugin plugin;
	private final World world;
	private final Map<KoiPond,List<Entity>> scenes = new EnumMap<>(KoiPond.class);
	private final Map<UUID,Long> clicked = new HashMap<>();
	private final Set<ItemDisplay> splashes = new HashSet<>();
	private BooleanSupplier enabled = () -> false, blessing = () -> false;
	private int tick;

	KoiGarden(HubPlugin plugin, World world) {
		this.plugin = plugin;
		this.world = world;
	}

	void start() {
		Bukkit.getServicesManager().register(KoiGarden.class, this, plugin, ServicePriority.Normal);
		Bukkit.getPluginManager().registerEvents(this, plugin);
		Bukkit.getScheduler().runTaskTimer(plugin, this::animate, 20, 5);
	}

	public void bind(BooleanSupplier enabled, BooleanSupplier blessing) {
		this.enabled = enabled;
		this.blessing = blessing;
	}

	public void close() {
		bind(() -> false, () -> false);
		splashes.forEach(Entity::remove);
		splashes.clear();
		clicked.clear();
		for (var pond : KoiPond.values()) remove(pond);
	}

	private void remove(KoiPond pond) {
		var old = scenes.remove(pond);
		if (old != null) old.forEach(Entity::remove);
	}

	@EventHandler(ignoreCancelled = true)
	public void unload(ChunkUnloadEvent event) {
		if (event.getWorld() != world) return;
		for (var pond : KoiPond.values()) {
			var list = scenes.get(pond);
			if (list != null && list.stream().anyMatch(e -> e.getLocation().getBlockX() >> 4 == event.getChunk().getX()
				&& e.getLocation().getBlockZ() >> 4 == event.getChunk().getZ())) remove(pond);
		}
	}

	@EventHandler
	public void use(PlayerInteractEntityEvent event) {
		if (!(event.getRightClicked() instanceof Interaction hit) || hit.getWorld() != world
			|| !hit.getScoreboardTags().contains("suihua_koi")) return;
		event.setCancelled(true);
		Player p = event.getPlayer();
		if (event.getHand() != EquipmentSlot.HAND || !enabled.getAsBoolean()
			|| clicked.getOrDefault(p.getUniqueId(),0L) > System.currentTimeMillis()) return;
		clicked.put(p.getUniqueId(), System.currentTimeMillis() + 350);
		p.performCommand("newyear koi");
	}

	@EventHandler public void at(PlayerInteractAtEntityEvent event) { use(event); }

	private static void setup(Entity e) {
		e.setPersistent(false);
		e.setInvulnerable(true);
		e.addScoreboardTag("suihua_koi");
		if (e instanceof Display d) {
			d.setBrightness(new Display.Brightness(14, 14));
			d.setViewRange(.65f);
		}
	}

	private static Transformation scale(float x, float y, float z) {
		return new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(x,y,z), new AxisAngle4f());
	}

	private void block(List<Entity> list, Location base, Material type, float x, float y, float z) {
		list.add(world.spawn(base, BlockDisplay.class, e -> {
			setup(e);
			e.setBlock(type.createBlockData());
			e.setTransformation(scale(x,y,z));
		}));
	}

	private ItemDisplay fish(Location at, Material type, float size) {
		return world.spawn(at, ItemDisplay.class, e -> {
			setup(e);
			e.setItemStack(new ItemStack(type));
			e.setTransformation(scale(size,size,size));
			e.setTeleportDuration(5);
		});
	}

	private Location swim(KoiPond pond, int side) {
		double phase = tick * .043 + pond.ordinal() + side;
		return new Location(world, pond.x + .5 + side * (10 + 4 * Math.sin(phase)), 64.76 + .05 * Math.sin(phase * 3),
			pond.z + .5 + 6 * Math.cos(phase), (float) Math.toDegrees(Math.atan2(Math.sin(phase) * -6, side * 4 * Math.cos(phase))), 0);
	}

	private void create(KoiPond pond) {
		List<Entity> list = new ArrayList<>();
		scenes.put(pond, list);
		int front = -Integer.signum(pond.z);
		var base = new Location(world, pond.x - 4.5, 65, pond.bank() + .5);
		for (int side : new int[]{-1,1}) {
			block(list, base.clone().add(side * 1.45 - .13,0,-.13), Material.MANGROVE_WOOD,.26f,2.6f,.26f);
			block(list, base.clone().add(side * 1.45 - .23,2.5,-.23), Material.OCHRE_FROGLIGHT,.46f,.61f,.46f);
			block(list, base.clone().add(side * 1.45 - .31,2.44,-.31), pond.glass,.62f,.75f,.62f);
			block(list, base.clone().add(side * 1.45 - .36,3.19,-.36), Material.POLISHED_BLACKSTONE,.72f,.13f,.72f);
		}
		block(list,base.clone().add(-1.6,.65,-.11),Material.DARK_OAK_PLANKS,3.2f,1.43f,.22f);
		block(list,base.clone().add(-1.72,2.08,-.19),Material.GOLD_BLOCK,3.44f,.06f,.38f);
		var face = base.clone().add(0,1,front * .14);
		face.setYaw(front > 0 ? 0 : 180);
		list.add(world.spawn(face,TextDisplay.class,e -> {
			setup(e);
			e.setBackgroundColor(Color.fromARGB(0,0,0,0));
			e.text(Component.text("✦ " + pond.title + " ✦\n右键 · 锦鲤迎春", TextColor.color(pond.rgb)));
			e.setTransformation(scale(1.42f,1.42f,1.42f));
		}));
		list.add(world.spawn(base,Interaction.class,e -> {
			setup(e);
			e.setInteractionWidth(2.6f);
			e.setInteractionHeight(2.2f);
		}));
		list.add(fish(swim(pond,-1),Material.TROPICAL_FISH,1.25f));
		list.add(fish(swim(pond,1),Material.SALMON,1.4f));
	}

	@EventHandler public void quit(PlayerQuitEvent event) { clicked.remove(event.getPlayer().getUniqueId()); }

	private void animate() {
		tick++;
		boolean live = enabled.getAsBoolean(), gold = live && blessing.getAsBoolean();
		for (var pond : KoiPond.values()) {
			if (!live || world.getPlayers().stream().noneMatch(p -> p.getLocation().distanceSquared(
				new Location(world,pond.x,65,pond.z)) < 44 * 44)) {
				remove(pond);
				continue;
			}
			var list = scenes.get(pond);
			if (list == null || list.stream().anyMatch(e -> !e.isValid())) {
				remove(pond);
				if (tick % 4 != 0 || !loaded(pond) || !pond.ready(world)) continue;
				create(pond);
				list = scenes.get(pond);
			}
			for (int side : new int[]{-1,1}) {
				var at = swim(pond,side);
				if (!at.isChunkLoaded()) { remove(pond); break; }
				list.get(list.size() - (side == 1 ? 1 : 2)).teleport(at);
				at.setY(65.08);
				if (gold || tick % 4 == 0) world.spawnParticle(Particle.DUST, at, gold ? 7 : 2,.8,.13,.8,0,
					new Particle.DustOptions(Color.fromRGB(gold ? 0xffc32c : pond.rgb),.75f));
			}
		}
	}

	private boolean loaded(KoiPond p) {
		for (int x = p.x-15 >> 4; x <= (p.x+15 >> 4); x++)
			for (int z = Math.min(p.z-6,p.bank()) >> 4; z <= (Math.max(p.z+6,p.bank()) >> 4); z++)
				if (!world.isChunkLoaded(x,z)) return false;
		return true;
	}

	/** 跃出水面再下潜，不生成可捕捞的活体。 */
	public void splash(Location at, KoiPond pond, boolean release) {
		if (at.getWorld() != world || !at.isChunkLoaded() || splashes.size() >= 16) return;
		at = at.clone();
		at.setY(65);
		world.playSound(at, Sound.ENTITY_FISHING_BOBBER_SPLASH,.7f,1.3f);
		world.playSound(at, Sound.BLOCK_AMETHYST_BLOCK_CHIME,.5f,1.35f);
		world.spawnParticle(Particle.SPLASH,at,18,.3,.12,.3,.08);
		var start = at.clone();
		var model = fish(start,Material.TROPICAL_FISH,1.5f);
		splashes.add(model);
		model.setTeleportDuration(2);
		new org.bukkit.scheduler.BukkitRunnable() {
			int frame;
			private void finish() {
				splashes.remove(model);
				model.remove();
				cancel();
			}
			public void run() {
				if (!model.isValid() || ++frame > 12) { finish(); return; }
				double f = frame / 12.0;
				Location next = start.clone().add(f * 1.6, Math.sin(f * Math.PI) * (release ? .5 : 1.55) - .7 * f,0);
				if (!next.isChunkLoaded()) { finish(); return; }
				next.setPitch((float) (40 - 80 * f));
				model.teleport(next);
				world.spawnParticle(Particle.DUST,next,4,.12,.08,.12,0,new Particle.DustOptions(Color.fromRGB(pond.rgb),1));
			}
		}.runTaskTimer(plugin,1,2);
	}

	String status() {
		long ready = Arrays.stream(KoiPond.values()).filter(p -> p.ready(world)).count();
		return "锦鲤池 " + ready + "/4 · 近场布景 " + scenes.size() + " · 活动 " + enabled.getAsBoolean();
	}
}
