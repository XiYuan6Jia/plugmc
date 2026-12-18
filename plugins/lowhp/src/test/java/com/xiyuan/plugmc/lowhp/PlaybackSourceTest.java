package com.xiyuan.plugmc.lowhp;

import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 回归测试：提示音必须走实体声源重载 {@code Player#playSound(Entity, ...)}，
 * 这样客户端才会用 EntityBoundSoundInstance 每 tick 跟随玩家位置；
 * 曾用 Location 重载，声音被钉在触发点，玩家走远就听不到。
 */
class PlaybackSourceTest {
	private record Call(String name, Object[] args) {
	}

	private static Player recordingPlayer(List<Call> calls) {
		return (Player) Proxy.newProxyInstance(
			PlaybackSourceTest.class.getClassLoader(),
			new Class<?>[]{Player.class},
			(proxy, method, args) -> {
				if (method.getDeclaringClass() == Object.class) {
					return switch (method.getName()) {
						case "hashCode" -> System.identityHashCode(proxy);
						case "equals" -> proxy == args[0];
						default -> "RecordingPlayer";
					};
				}
				calls.add(new Call(method.getName(), args == null ? new Object[0] : args));
				return defaultValue(method.getReturnType());
			}
		);
	}

	private static Object defaultValue(Class<?> type) {
		if (!type.isPrimitive()) {
			return null;
		}
		if (type == boolean.class) {
			return false;
		}
		if (type == void.class) {
			return null;
		}
		return type == long.class ? 0L : type == float.class ? 0f : type == double.class ? 0d : 0;
	}

	private static LowHpConfig config() {
		return new LowHpConfig(
			true, 0.3, 0.45, 120, 1.0, 1.0f, true, false,
			Set.of(Alert.A, Alert.B), "", "", 20103,
			List.of(97, 0), List.of(97, 99), 60, false, "x"
		);
	}

	@Test
	void playNowUsesPlayerEntityAsSoundSource() {
		List<Call> calls = new ArrayList<>();
		Player player = recordingPlayer(calls);
		// 时长表为空：不安排自动停止任务，不需要 Bukkit 调度器
		AlertService service = new AlertService(null, config());

		assertTrue(service.playNow(player, Alert.A));
		List<Call> sounds = calls.stream().filter(call -> call.name().equals("playSound")).toList();
		assertEquals(1, sounds.size(), "应当恰好调用一次 playSound");
		Call call = sounds.get(0);
		assertEquals(5, call.args().length);
		assertTrue(call.args()[0] == player,
			"声源必须是玩家实体（Entity 重载）；Location 重载会让声音钉在原地");
		assertFalse(call.args()[0] instanceof Location);
		assertEquals("lowhp:alert.a", call.args()[1]);
		assertEquals(SoundCategory.PLAYERS, call.args()[2]);
		assertEquals(1.0f, call.args()[3]);
		assertEquals(1.0f, call.args()[4]);
		assertNotNull(service.currentAlert(player));
	}

	@Test
	void stopStillStopsTheSameSoundKey() {
		List<Call> calls = new ArrayList<>();
		Player player = recordingPlayer(calls);
		AlertService service = new AlertService(null, config());
		service.playNow(player, Alert.B);
		assertTrue(service.stop(player));
		Call stop = calls.stream().filter(call -> call.name().equals("stopSound")).findFirst().orElseThrow();
		assertEquals("lowhp:alert.b", stop.args()[0]);
		assertEquals(SoundCategory.PLAYERS, stop.args()[1]);
		assertFalse(service.stop(player));
	}
}