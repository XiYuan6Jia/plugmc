package com.xiyuan.plugmc.newyear;

import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Firework;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

import static org.bukkit.FireworkEffect.Type.*;

final class FireworkScore {
	static final String TAG = "plugmc_gala_2027";
	private static final Color VERMILION = Color.fromRGB(0xff2421);
	private static final Color GOLD = Color.fromRGB(0xffbf37);
	private static final Color ROSE = Color.fromRGB(0xff72b2);
	private static final Color JADE = Color.fromRGB(0x27efcc);
	private static final Color INDIGO = Color.fromRGB(0x7957ff);
	private static final String[] DIGITS = {
		"111 111 111 111", "001 101 001 001", "111 101 111 010", "100 101 100 010", "111 111 111 010"
	};

	record Shot(double x, double y, double z, FireworkEffect.Type shape, Color color, Color fade, boolean glitter) {}

	/** 一拍 250 ms，同一份编排依次发送至三个世界。 */
	static List<Shot> shots(int beat) {
		List<Shot> out = new ArrayList<>();
		if (beat < 0 || beat >= 240) return out;
		if (beat == 0 || beat == 236) {
			for (int i = -2; i <= 2; i++)
				out.add(new Shot(i * 9, 29 - Math.abs(i) * 5, -18, i == 0 ? BALL_LARGE : STAR,
					i % 2 == 0 ? VERMILION : GOLD, Color.WHITE, true));
		} else if (beat < 56) {
			// 第一幕 · 花开。两翼轮流向中间收拢。
			if (beat % 4 == 0) {
				int step = beat / 4 % 5;
				for (int s : new int[]{-1, 1})
					out.add(new Shot(s * (18 - step * 4), 17 + step * 3, -16, step == 4 ? BALL_LARGE : BALL,
						s < 0 ? ROSE : VERMILION, GOLD, step == 4));
			}
		} else if (beat < 120) {
			// 第二幕 · 星河。对向旋转，升高后重新落回外圈。
			if (beat % 2 == 0) {
				double a = (beat - 56) * Math.PI / 16;
				for (int s : new int[]{-1, 1})
					out.add(new Shot(s * Math.cos(a) * 16, 20 + (beat - 56) % 32 * .42,
						-11 + s * Math.sin(a) * 12, beat % 8 == 0 ? STAR : BURST, s < 0 ? JADE : INDIGO, Color.WHITE, false));
			}
		} else if (beat < 176) {
			// 第三幕 · 岁月。留出中间的年份字样。
			if (beat % 8 == 0) {
				for (int s : new int[]{-1, 1})
					out.add(new Shot(17 * s, 18 + beat % 3 * 3, -19, STAR, GOLD, ROSE, true));
			}
		} else if (beat < 232 && beat % (beat < 208 ? 4 : 2) == 0) {
			// 终幕 · 满城金雨。
			for (int i = -1; i <= 1; i++) {
				double x = i * 13 + Math.sin(beat * .5) * 4;
				out.add(new Shot(x, 19 + (beat / 2 + i * 3) % 10, -17 + i * 4,
					beat % 8 == 0 ? BALL_LARGE : BALL, beat % 4 == 0 ? VERMILION : GOLD, GOLD, true));
			}
		}
		return out;
	}

	static void launch(Location origin, Shot shot) {
		Location point = origin.clone().add(shot.x, shot.y, shot.z);
		point.getWorld().spawn(point, Firework.class, rocket -> {
			rocket.addScoreboardTag(TAG);
			rocket.setPersistent(false);
			var meta = rocket.getFireworkMeta();
			meta.clearEffects();
			meta.setPower(1);
			meta.addEffect(FireworkEffect.builder().with(shot.shape).withColor(shot.color)
				.withFade(shot.fade).trail(true).flicker(shot.glitter).build());
			rocket.setFireworkMeta(meta);
			rocket.setVelocity(new Vector(shot.x * .005, .34, 0));
			rocket.setTicksToDetonate(shot.glitter ? 5 : 9);
		});
	}

	static void year(Location origin, int beat) {
		if (beat < 120 || beat >= 176 || beat % 2 != 0) return;
		// 朝向南侧观众，字的上端向观众倾斜，避免仰视时笔画被压扁。
		for (int row = 0; row < DIGITS.length; row++) {
			for (int col = 0; col < DIGITS[row].length(); col++) {
				if (DIGITS[row].charAt(col) != '1') continue;
				var dust = new Particle.DustOptions((col + beat / 2) % 15 < 3 ? Color.WHITE : GOLD, 3.6f);
				origin.getWorld().spawnParticle(Particle.DUST, origin.getX() + (col - 7) * 1.12,
					origin.getY() + 24 - row * .8, origin.getZ() - 20 - row * .8,
					4, .08, .08, .08, 0, dust, true);
			}
		}
	}

	private FireworkScore() {}
}
