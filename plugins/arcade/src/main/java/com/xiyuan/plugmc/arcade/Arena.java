package com.xiyuan.plugmc.arcade;

import java.util.*;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.inventory.ItemStack;
import net.kyori.adventure.text.Component;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.Material.*;

/** All coordinates are relative to the instance origin. Only this match owns these entities. */
class Arena {
	final World w;
	final Arcade a;
	final List<Entity> props=new ArrayList<>();
	Arena(Arcade a,World w) { this.a=a; this.w=w; }
	void set(int x,int y,int z,Material m) {
		Block b=w.getBlockAt(x,y,z);
		if (b.getType()!=m) b.setType(m,false);
	}
	void box(int x,int y,int z,int dx,int dy,int dz,Material m) {
		for(int i=x;i<x+dx;i++) for(int j=y;j<y+dy;j++) for(int k=z;k<z+dz;k++) set(i,j,k,m);
	}
	Location at(int x,double y,int z) { return new Location(w,x+.5,y,z+.5,180,10); }
	TextDisplay sign(int x,double y,int z,String line) {
		var d=w.spawn(at(x,y,z),TextDisplay.class,t->{
			t.setPersistent(false);
			t.setBillboard(Display.Billboard.CENTER);
			t.setShadowed(true);
			t.text(Component.text(line,GOLD));
		});
		props.add(d);
		return d;
	}
	ItemStack tool(Material m,String name,int n) {
		var stack=new ItemStack(m,n);
		stack.editMeta(meta->{
			meta.displayName(Component.text(name,GOLD));
			meta.setUnbreakable(true);
			meta.getPersistentDataContainer().set(new NamespacedKey(a,"temporary"),org.bukkit.persistence.PersistentDataType.BYTE,(byte)1);
		});
		return stack;
	}
	public void close() { props.forEach(Entity::remove); props.clear(); }
}
