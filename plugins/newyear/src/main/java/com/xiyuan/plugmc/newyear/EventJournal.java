package com.xiyuan.plugmc.newyear;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;

import static com.xiyuan.plugmc.newyear.EventTokenService.*;
import static com.xiyuan.plugmc.newyear.EventTokenService.Action.*;
import static com.xiyuan.plugmc.newyear.FestivalGoods.Period;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static org.bukkit.persistence.PersistentDataType.LONG;

/** 每个订单先写 pending。背包与最后单号一起存入玩家档，最后原子改名提交。 */
final class EventJournal {
	private static final Gson JSON = new GsonBuilder().create();
	private final Path folder;
	private final org.bukkit.NamespacedKey marker;
	private final NavigableMap<Long, Entry> entries = new TreeMap<>();
	private final Map<UUID, Entry> pending = new HashMap<>();
	private long last;

	EventJournal(Path base, EventCurrency currency) throws IOException {
		String id = currency.eventId() + "_" + currency.issueYear() + "_" + currency.currencyId();
		folder = Files.createDirectories(base.resolve(id));
		marker = EventCurrency.key("last_" + id);
		try (var files = Files.list(folder)) {
			for (Path file : files.toList()) {
				String name = file.getFileName().toString();
				if (!name.endsWith(".json") && !name.endsWith(".pending")) continue;
				Entry e = JSON.fromJson(Files.readString(file), Entry.class);
				if (e.number() <= 0 || e.player() == null || e.action() == null || e.source() == null || e.reference() == null
					|| e.shop() == null || e.name() == null || e.balance() < 0 || !name.startsWith(e.number() + "."))
					throw new IOException("活动流水损坏 " + name);
				last = Math.max(last, e.number());
				if (name.endsWith(".pending")) {
					if (pending.put(e.player(), e) != null) throw new IOException("多个待核对订单 " + name);
				} else if (entries.put(e.number(), e) != null) throw new IOException("重复单号 " + name);
			}
		}
	}

	Collection<Entry> all() { return Collections.unmodifiableCollection(entries.values()); }
	Entry get(long number) { return entries.get(number); }
	boolean reserved(String ref) {
		return java.util.stream.Stream.concat(entries.values().stream(), pending.values().stream())
			.anyMatch(e -> e.action() == RELEASE && ref.equals(e.reference()));
	}
	int unsettled() { return pending.size(); }
	long next() { return last + 1; }

	private Path pendingFile(Entry e) { return folder.resolve(e.number() + ".pending"); }

	void prepare(Entry e) throws IOException {
		if (pending.containsKey(e.player()) || e.number() != next()) throw new IOException("订单尚未核对");
		Path temp = folder.resolve(e.number() + ".tmp");
		Files.writeString(temp, JSON.toJson(e));
		try (var channel = FileChannel.open(temp, StandardOpenOption.WRITE)) { channel.force(true); }
		Files.move(temp, pendingFile(e), ATOMIC_MOVE);
		last = e.number();
		pending.put(e.player(), e);
	}

	private void commit(Entry e) throws IOException {
		Files.move(pendingFile(e), folder.resolve(e.number() + ".json"), ATOMIC_MOVE);
		entries.put(e.number(), e);
		pending.remove(e.player());
	}

	private void abort(Entry e) throws IOException {
		Files.delete(pendingFile(e));
		pending.remove(e.player());
	}

	void recover(Player p) throws IOException {
		var e = pending.get(p.getUniqueId());
		if (e == null) return;
		long saved = p.getPersistentDataContainer().getOrDefault(marker, LONG, 0L);
		if (saved == e.number()) commit(e);
		else if (saved < e.number()) abort(e);
		else throw new IOException("异常存档单号 " + saved);
	}

	void record(Entry e) throws IOException {
		prepare(e);
		commit(e);
	}

	void apply(Player p, Entry e, org.bukkit.inventory.ItemStack[] contents) throws IOException {
		apply(p,e,contents,()->{},()->{});
	}

	void apply(Player p, Entry e, org.bukkit.inventory.ItemStack[] contents, Runnable attach, Runnable rollback) throws IOException {
		var inv = p.getInventory();
		var previous = inv.getContents();
		var data = p.getPersistentDataContainer();
		long before = data.getOrDefault(marker, LONG, 0L);
		prepare(e);
		try {
			attach.run();
			inv.setContents(contents);
			data.set(marker, LONG, e.number());
			p.saveData();
		} catch (RuntimeException failure) {
			rollback.run();
			inv.setContents(previous);
			data.set(marker, LONG, before);
			p.saveData();
			abort(e);
			throw failure;
		}
		commit(e);
	}

	static long day(long time) {
		return Instant.ofEpochMilli(time).atZone(FestivalClock.ZONE).toLocalDate().toEpochDay();
	}

	int count(UUID player, Action action, String source, Period period, long now) {
		int count = 0;
		for (Entry e : entries.descendingMap().values()) {
			if (!e.player().equals(player)) continue;
			if (action == PURCHASE && e.action() == RESET && ("all".equals(e.source()) || source.equals(e.source()))) break;
			if (e.action() == action && e.source().equals(source) && (period != Period.DAILY || day(e.time()) == day(now))) count++;
		}
		return count;
	}

	int sold(String product) {
		return (int) java.util.stream.Stream.concat(entries.values().stream(), pending.values().stream()).filter(e -> e.action() == PURCHASE && e.source().equals(product)).count();
	}

	String summary() {
		int issued = 0, spent = 0, returned = 0;
		for (Entry e : all()) {
			if (e.action() == REFUND) returned += e.amount();
			else if (e.amount() > 0) issued += e.amount();
			else spent -= e.amount();
		}
		return "发行 " + issued + " · 消耗 " + spent + " · 返还 " + returned + " · 待核对 " + unsettled();
	}

	String check(EventCurrency currency) throws IOException {
		var disk = new EventJournal(folder.getParent(), currency);
		if (!disk.entries.equals(entries) || !disk.pending.equals(pending)) throw new IOException("内存与磁盘流水不一致");
		Set<Long> refunds = new HashSet<>();
		for (Entry e : all()) {
			boolean valid = switch (e.action()) {
				case ISSUE, REWARD, RELEASE -> e.amount() > 0;
				case DEBIT, PURCHASE -> e.amount() < 0;
				case REFUND -> {
					long order = Long.parseLong(e.reference());
					var debit = get(order);
					yield debit != null && debit.action() == DEBIT && debit.player().equals(e.player())
						&& e.amount() == -debit.amount() && refunds.add(order);
				}
				default -> e.amount() == 0;
			};
			if (!valid) throw new IOException("活动流水异常 #" + e.number());
		}
		return (pending.isEmpty() ? "自检通过" : "有待核对订单") + " · " + entries.size() + " 笔 · " + summary();
	}
}
