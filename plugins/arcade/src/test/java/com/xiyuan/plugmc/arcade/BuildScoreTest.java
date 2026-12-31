package com.xiyuan.plugmc.arcade;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BuildScoreTest {
	@Test void catalog() throws Exception {
		var ids=new java.util.HashSet<String>();
		var forms=new java.util.HashSet<String>();
		try(var in=new java.io.BufferedReader(new java.io.InputStreamReader(getClass().getResourceAsStream("/blueprints.txt"),java.nio.charset.StandardCharsets.UTF_8))){
			for(String line:in.lines().filter(l->!l.isBlank()&&!l.startsWith("#")).toList()){
				var f=line.split(" +");
				int size=Integer.parseInt(f[3])*2+3;
				assertTrue(ids.add(f[0]));
				assertTrue(f.length-6<=size, f[0]);
				StringBuilder form=new StringBuilder();
				for(int i=6;i<f.length;i++) {
					String[] rows=f[i].split("/");
					assertTrue(rows.length<=size,f[0]);
					for(var row:rows)assertTrue(row.length()<=size,f[0]);
					form.append(f[i].replaceAll("[A-Z]","#")).append(" ");
				}
				assertTrue(forms.add(form.toString()),f[0]);
			}
		}
		assertTrue(ids.size()>=40);
	}
	@Test void distinctMistakesAndOverfill(){
		var c=new BuildScore.Count();
		c.mark("stone","stone");
		c.mark("stairs[north]","stairs[south]");
		c.mark("slab",null);
		c.mark(null,"stone");
		c.mark(null,null);
		assertEquals(new BuildScore(1,1,1,1,43),c.score(43));
		assertEquals(2500,c.score(43).basis());
		for(int i=0;i<121;i++) c.mark(null,"stone");
		assertEquals(80,c.score(43).basis());
	}
	@Test void accuracyThenTime(){
		assertTrue(new BuildScore(3,0,0,0,120).compareTo(new BuildScore(2,1,0,0,10))<0);
		assertTrue(new BuildScore(1,0,1,0,42).compareTo(new BuildScore(2,0,2,0,43))<0);
	}
}
