package com.xiyuan.plugmc.arcade;

import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;

import static org.bukkit.Sound.*;
import static org.bukkit.SoundCategory.BLOCKS;
import static org.bukkit.SoundCategory.HOSTILE;

/** One mixer per participant. Keep the closest source for each cue, never queue the horde. */
final class BattleMix {
	enum Cue {
		CANNON(12), ARROW(8), FIRE(12), FROST(14), ARC(12), BLESSING(80),
		VOICE(54), ATTACK(14), HURT(16), DEATH(14), BREACH(10);
		final int gap;
		Cue(int gap) { this.gap = gap; }
	}

	private static final Cue[] CUES = Cue.values();
	private final int[] next = new int[CUES.length];
	private final Source[] pending = new Source[CUES.length];
	private Source impact;
	private int impactAt;

	private record Source(Location at, Sound sound, SoundCategory channel, float gain, float pitch,
			double distanceSquared, Location impact) {}

	void offer(Player p, int now, Cue cue, Location at, Sound sound, SoundCategory channel, float gain, float pitch) {
		offer(p, now, cue, at, sound, channel, gain, pitch, null);
	}

	private void offer(Player p, int now, Cue cue, Location at, Sound sound, SoundCategory channel, float gain,
			float pitch, Location target) {
		int i = cue.ordinal();
		if (sound == null || now < next[i] || p.getWorld() != at.getWorld()) return;
		double d = p.getLocation().distanceSquared(at);
		if (d > 48 * 48 || pending[i] != null && pending[i].distanceSquared <= d) return;
		pending[i] = new Source(at.clone(), sound, channel, gain, pitch, d, target == null ? null : target.clone());
	}

	void tower(Player p, int now, Defence.Tower tower, Location muzzle, Location target) {
		switch (tower) {
			case BOW -> offer(p, now, Cue.ARROW, muzzle, ITEM_CROSSBOW_SHOOT, BLOCKS, .50f, 1.25f);
			case FIRE -> offer(p, now, Cue.FIRE, muzzle, ENTITY_BLAZE_SHOOT, BLOCKS, .53f, .92f);
			case FROST -> offer(p, now, Cue.FROST, target, BLOCK_GLASS_BREAK, BLOCKS, .42f, 1.42f);
			case ARC -> offer(p, now, Cue.ARC, target, BLOCK_RESPAWN_ANCHOR_CHARGE, BLOCKS, .48f, 1.7f);
			case BOMB -> offer(p, now, Cue.CANNON, muzzle, ENTITY_BREEZE_SHOOT, BLOCKS, .86f, .63f, target);
			case AURA -> offer(p, now, Cue.BLESSING, muzzle, BLOCK_AMETHYST_BLOCK_CHIME, BLOCKS, .46f, 1.35f);
		}
	}

	void voice(Player p, int now, Defence.Breed breed, Location at) {
		Sound cry = switch (breed) {
			case WALK, BOOM -> ENTITY_ZOMBIE_AMBIENT;
			case BONE -> ENTITY_SKELETON_AMBIENT;
			case RUSH -> ENTITY_SPIDER_AMBIENT;
			case IRON -> ENTITY_HUSK_AMBIENT;
			case MIST -> ENTITY_VEX_AMBIENT;
			case HEX, ICE -> ENTITY_WITCH_AMBIENT;
			case SPLIT, TINY -> ENTITY_SLIME_SQUISH;
			case SMASH, KING -> ENTITY_RAVAGER_ROAR;
			case ROOT -> ENTITY_IRON_GOLEM_ATTACK;
		};
		offer(p, now, Cue.VOICE, at, cry, HOSTILE, .65f, breed == Defence.Breed.TINY ? 1.4f : .91f);
	}

	void flush(Player p, int now) {
		// Impacts use the match clock, so quitting or ending the round cancels them automatically.
		if (impact != null && now >= impactAt) {
			play(p, impact.impact, ENTITY_GENERIC_EXPLODE, BLOCKS, .68f, .88f);
			impact = null;
		}
		int played = 0;
		for (Cue cue : CUES) {
			int i = cue.ordinal();
			Source s = pending[i];
			if (s == null) continue;
			pending[i] = null;
			if (played >= 3) continue;
			play(p, s.at, s.sound, s.channel, s.gain, s.pitch);
			next[i] = now + cue.gap;
			played++;
			if (s.impact != null) {
				impact = s;
				impactAt = now + 2;
			}
		}
	}

	// Compress distant sources into the client's audible radius without turning up nearby shots.
	private static void play(Player p, Location at, Sound sound, SoundCategory channel, float gain, float pitch) {
		Location ear = p.getEyeLocation();
		if (at.getWorld() != ear.getWorld()) return;
		double d = ear.distance(at);
		if (d > 48) return;
		Location source = d <= 7 ? at : ear.add(at.toVector().subtract(ear.toVector()).multiply((7 + (d - 7) * .14) / d));
		p.playSound(source, sound, channel, gain, pitch);
	}
}
