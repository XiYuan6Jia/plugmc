package com.xiyuan.plugmc.hub;

import org.bukkit.entity.ArmorStand;
import org.bukkit.util.EulerAngle;

import static java.lang.Math.*;

/** 每位游客使用各自的节奏。行走路线沿平坦的桥面或街道，停稳后再转身。 */
enum FestivalMotion {
	LOOK("赏景"), WAVE("招手"), OFFER("递物"), SHOW("介绍"), WALK("散步"), BOW("作揖");

	final String label;

	FestivalMotion(String label) {
		this.label = label;
	}

	record Stride(double offset, double yaw, double swing) {}

	static Stride stride(int ticks) {
		int phase = floorMod(ticks, 160);
		int step = phase % 80;
		double facing = phase < 80 ? 0 : 180;
		double progress = min(1, step / 60.0);
		double turn = max(0, min(1, (step - 62) / 16.0));
		return new Stride((phase < 80 ? 1 : -1) * (4 * progress - 2),
			facing + 180 * smooth(turn), 30 * sin(progress * 6 * PI));
	}

	private static double smooth(double v) {
		return v * v * (3 - 2 * v);
	}

	private static EulerAngle pose(double x, double y, double z) {
		return new EulerAngle(toRadians(x), toRadians(y), toRadians(z));
	}

	void apply(ArmorStand stand, FestivalCrowd.Guest guest, int ticks) {
		int t = floorMod(ticks, 144);
		double reach = smooth(min(1, max(0, min(t / 14.0, (84 - t) / 16.0))));
		double look = sin(ticks * .053);
		stand.setHeadPose(pose(3 + 4 * look, 14 * look, 0));
		switch (this) {
			case WAVE -> {
				// 左手招呼，右手继续提灯或拿货。
				stand.setRightArmPose(pose(-21, 0, 7));
				stand.setLeftArmPose(pose(-26 * reach, 0, -9 - (135 + 22 * sin(t * .32)) * reach));
			}
			case OFFER -> {
				stand.setRightArmPose(pose(-33 - 47 * reach, -5, 4));
				stand.setLeftArmPose(pose(-16 - 43 * reach, 18 * reach, -6));
				stand.setHeadPose(pose(15 * reach, 7 * look, 0));
			}
			case SHOW -> {
				stand.setRightArmPose(pose(-24, 0, 5));
				stand.setLeftArmPose(pose(-18, 0, -24 - 67 * reach));
				stand.setHeadPose(pose(2, 36 * reach, 0));
			}
			case BOW -> {
				stand.setHeadPose(pose(4 + 26 * reach, 0, 0));
				stand.setBodyPose(pose(12 * reach, 0, 0));
				stand.setRightArmPose(pose(-30 - 40 * reach, -20, 0));
				stand.setLeftArmPose(pose(-30 - 40 * reach, 20, 0));
			}
			case WALK -> {
				var step = stride(ticks);
				double swing = step.swing();
				stand.setRightLegPose(pose(swing, 0, 1));
				stand.setLeftLegPose(pose(-swing, 0, -1));
				stand.setRightArmPose(pose(-16 - .7 * swing, 0, 6));
				stand.setLeftArmPose(pose(swing, 0, -6));
				var at = stand.getLocation();
				at.setZ(guest.z() + .5 + step.offset());
				at.setYaw((float) step.yaw());
				stand.teleport(at);
			}
			case LOOK -> throw new IllegalStateException("赏景使用原生人偶");
		}
	}
}
