package com.xiyuan.plugmc.ceremony;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class HostCuesTest {
	private final UUID host = UUID.randomUUID();
	private final HostCues cues = new HostCues();
	private final Registry.Show show = new CeremonyTest().fresh();
	HostCuesTest(){show.host=host.toString();}

	@Test void commandsHaveNoTrailingSpace(){
		assertEquals("/ceremony",HostCues.command(""));
		assertEquals("/ceremony",HostCues.command("  "));
		assertEquals("/ceremony cue abc read",HostCues.command(" cue abc read "));
	}

	@Test void readsMusicPromptsAndUnrelatedSavesAreReusable(){
		String key=cues.key(host,show);
		for(int i=0;i<8;i++){
			show.revision++;
			assertTrue(cues.valid(host,show,key));
			assertEquals(key,cues.key(host,show));
		}
		assertFalse(cues.valid(host,show,key+"x"));
		assertFalse(cues.valid(UUID.randomUUID(),show,key));
		assertTrue(cues.valid(host,show,key));
	}

	@Test void oldVisitsDoNotReviveAndDrillsDoNotShareAccess(){
		String first=cues.key(host,show);
		cues.invalidate(show);
		show.index++;
		assertFalse(cues.valid(host,show,first));
		show.index--;
		assertFalse(cues.valid(host,show,first));
		String second=cues.key(host,show);
		var drill=show.rehearsal();
		drill.host=host.toString();
		assertFalse(cues.valid(host,drill,second));
		String trial=cues.key(host,drill);
		cues.leave(host);
		assertFalse(cues.valid(host,show,second));
		assertFalse(cues.valid(host,drill,trial));
	}

	@Test void transferAndClosingBlockOldAccess(){
		var key=cues.key(host,show);
		show.host=UUID.randomUUID().toString();
		assertFalse(cues.valid(host,show,key));
		assertThrows(IllegalStateException.class,()->cues.key(host,show));
		cues.invalidate(show);
		show.host=host.toString();
		assertFalse(cues.valid(host,show,key));
		key=cues.key(host,show);
		show.state="已结束";
		assertFalse(cues.valid(host,show,key));
	}
}
