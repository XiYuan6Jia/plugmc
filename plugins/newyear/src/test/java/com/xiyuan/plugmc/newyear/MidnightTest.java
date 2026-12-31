package com.xiyuan.plugmc.newyear;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.*;
import java.util.*;

import static com.xiyuan.plugmc.newyear.FestivalClock.MIDNIGHT;
import static org.junit.jupiter.api.Assertions.*;

class MidnightTest {
	@TempDir Path dir;

	@Test void delayedTickAndRestartKeepOnlyOriginalWitnesses() throws Exception {
		var path = dir.resolve("watch.json");
		UUID a = UUID.randomUUID(), b = UUID.randomUUID();
		var players = new HashSet<>(List.of(a));
		var ledger = new MidnightLedger(path, MIDNIGHT - 100000);
		assertFalse(ledger.observe(MIDNIGHT - 1, players));
		assertFalse(Files.exists(path));
		assertTrue(ledger.observe(MIDNIGHT + 1000, players));
		players.add(b);
		ledger.save();
		var bytes = Files.readAllBytes(path);
		assertFalse(ledger.observe(MIDNIGHT + 2000, players));
		ledger = new MidnightLedger(path, MIDNIGHT + 3000);
		assertFalse(ledger.observe(MIDNIGHT + 4000, players));
		ledger.save();
		assertTrue(ledger.present(a));
		assertFalse(ledger.present(b));
		assertArrayEquals(bytes, Files.readAllBytes(path));
	}

	@Test void firstBootAfterMidnightNeverGuesses() throws Exception {
		var file = dir.resolve("missed.json");
		var ledger = new MidnightLedger(file, MIDNIGHT);
		var online = UUID.randomUUID();
		assertFalse(ledger.observe(MIDNIGHT + 1, Set.of(online)));
		ledger.save();
		ledger = new MidnightLedger(file, MIDNIGHT + 1000);
		assertTrue(ledger.missed());
		assertFalse(ledger.present(online));
	}

	@Test void failedSaveRetainsFirstSnapshot() throws Exception {
		var file = dir.resolve("watch.json");
		var ledger = new MidnightLedger(file, MIDNIGHT - 1);
		UUID online = UUID.randomUUID();
		assertTrue(ledger.observe(MIDNIGHT, Set.of(online)));
		Files.writeString(file, "other record");
		assertThrows(FileAlreadyExistsException.class, ledger::save);
		assertEquals("other record", Files.readString(file));
		assertFalse(ledger.present(online));
		assertTrue(ledger.needsSave());
		assertFalse(ledger.observe(MIDNIGHT + 5000, Set.of()));
	}
}
