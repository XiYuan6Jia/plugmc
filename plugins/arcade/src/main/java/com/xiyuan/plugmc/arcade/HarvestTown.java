package com.xiyuan.plugmc.arcade;

import java.util.*;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.inventory.ItemStack;
import net.kyori.adventure.text.Component;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.Material.*;

/** Three orthogonal, measured roads. Monster motion uses the very same samples as the paving. */
class HarvestTown extends Arena {
	record Point(int x,int z) {
		int distance(Point p){int dx=x-p.x,dz=z-p.z;return dx*dx+dz*dz;}
	}
	static final int Y=81;
	static final List<Point> SITES=List.of(new Point(-6,4),new Point(6,4),new Point(-6,-5),new Point(6,-5),
		new Point(-15,-3),new Point(17,3),new Point(-22,-12),new Point(25,10),
		new Point(-4,-15),new Point(12,-21),new Point(-13,-21),new Point(3,-26));
	final List<List<Point>> lanes=new ArrayList<>();
	final Map<Point,TextDisplay> labels=new LinkedHashMap<>();
	HarvestTown(Arcade a,World w){super(a,w);}
	void buildTown() {
		w.setTime(13000);
		w.setDifficulty(Difficulty.NORMAL);
		for(int x=-40;x<=40;x++) for(int z=-40;z<=34;z++){
			set(x,79,z,DIRT);
			set(x,80,z,(x*x+z*z)%11==0?MOSS_BLOCK:GRASS_BLOCK);
			if(Math.abs(x)==38||z==-38||z==32) {
				int h=2+Math.floorMod(x+z,3);
				box(x,Y,z,1,h,1,STONE_BRICKS);
				if((x+z)%5==0){box(x,Y,z,1,5,1,SPRUCE_LOG);set(x,86,z,JACK_O_LANTERN);}
			}
		}
		for(int i=-34;i<=34;i+=5){
			tree(i,-35,5+Math.floorMod(i,4));
			if(i<30) {tree(-36,i,6);tree(36,i,8);}
			if(Math.abs(i)>6)tree(i,29,5);
		}
		// Orchards, hay carts and crooked garden paths beyond the three lanes.
		for(int i=0;i<6;i++) {
			int z=-29+4*i;
			tree(-28,z,4+i%3);
			if(i<4)tree(11+i*4,28,4+i%2);
		}
		for(int x:new int[]{-24,-20,19,24}) {
			int z=x<0?7:14;
			box(x-1,81,z,3,1,2,HAY_BLOCK);
			set(x,82,z,HAY_BLOCK);
			for(int dx:new int[]{-2,2})set(x+dx,81,z,SPRUCE_LOG);
		}
		for(int i=0;i<180;i++) {
			int x=Math.floorMod(i*31,67)-33,z=Math.floorMod(i*13,57)-31;
			if(Math.abs(x)<12 || Math.abs(z)<10 || !w.getBlockAt(x,81,z).isEmpty())continue;
			set(x,81,z,i%4==0?POPPY:i%4==1?DANDELION:SHORT_GRASS);
		}
		for(int x=16;x<32;x++) for(int z=-26;z<-9;z++){
			set(x,80,z,x%4==0?BLUE_TERRACOTTA:PODZOL);
			if(x%4!=0&&z%2==0)set(x,Y,z,(x+z)%5==0?JACK_O_LANTERN:PUMPKIN);
		}
		for(int i=-8;i<=8;i++){
			box(-32,Y,-8+i,1,8-Math.abs(i)/2,1,i%3==0?TUFF:DEEPSLATE);
			if(Math.abs(i)<4)box(-32,Y,-8+i,1,4,1,BLACK_CONCRETE);
		}
		house(-22,16,SPRUCE_PLANKS,BRICKS);
		house(21,20,STRIPPED_OAK_WOOD,DARK_OAK_PLANKS);
		house(-20,-24,STRIPPED_SPRUCE_WOOD,CUT_COPPER);
		house(0,22,BIRCH_PLANKS,RED_TERRACOTTA);
		for(int i=0;i<11;i++){
			int r=i<5?3:2;
			box(28-r,Y+i,-19-r,2*r+1,1,2*r+1,i%4==0?SPRUCE_PLANKS:CALCITE);
		}
		for(int r=4;r>=0;r--)box(28-r,96-r,-19-r,2*r+1,1,2*r+1,DARK_OAK_PLANKS);
		for(int i=-6;i<=6;i++)for(int s:new int[]{-1,1}){
			set(28+i,91+s*i,-14,SPRUCE_LOG);
			if(Math.abs(i)>=2)set(28+i,91+s*i+Integer.signum(i),-14,WHITE_WOOL);
		}
		set(28,91,-13,GOLD_BLOCK);
		box(-2,80,4,5,1,15,COBBLESTONE);
		road("北 · 枫林",0,-32, 0,-25, 8,-25, 8,-16, 0,-16, 0,-4);
		road("西 · 废矿",-30,-8, -18,-8, -18,0, -4,0);
		road("东 · 农场",32,6, 22,6, 22,-3, 13,-3, 13,0, 4,0);
		for(int x:new int[]{-1,1})for(int z:new int[]{-1,1})lantern(10*x,10*z);
		for(int z:new int[]{8,15}) for(int x:new int[]{-4,4})lantern(x,z);
		// Ribbed lantern, carved eyes and a bent stalk.
		for(int y=0;y<=6;y++){
			int r=y==0||y==6?2:3;
			for(int x=-r;x<=r;x++)for(int z=-r;z<=r;z++){
				if(x*x+z*z>r*r+4)continue;
				set(x,Y+y,z,(x+z)%3==0?JACK_O_LANTERN:ORANGE_CONCRETE);
			}
		}
		for(int z:new int[]{-3,3}){
			for(int x:new int[]{-1,1})set(x,85,z,SHROOMLIGHT);
			box(-1,83,z,3,1,1,GLOWSTONE);
			for(int x:new int[]{-2,2})set(x,84,z,SHROOMLIGHT);
		}
		box(0,88,0,1,2,1,GREEN_TERRACOTTA);
		box(0,89,0,3,1,1,GREEN_WOOL);
		sign(0,91,0,"✦ 暮色南瓜镇 · 守护灯芯 ✦");
		for(var s:SITES){
			box(s.x-1,80,s.z-1,3,1,3,POLISHED_BLACKSTONE_BRICKS);
			set(s.x,80,s.z,GOLD_BLOCK);
			set(s.x,81,s.z,CHISELED_COPPER);
			labels.put(s,sign(s.x,82.5,s.z,"右键建塔"));
		}
		box(-2,81,16,5,1,1,SPRUCE_PLANKS);
		for(int i=-3;i<=3;i++) box(i,85,15,1,1,4,i%2==0?ORANGE_WOOL:WHITE_WOOL);
		for(int x:new int[]{-3,3})box(x,81,16,1,4,1,SPRUCE_FENCE);
		props.add(w.spawn(at(0,81,17),Villager.class,v->{v.setAI(false);v.setPersistent(false);v.setInvulnerable(true);}));
		sign(0,84,16,"补给商人 · 右键柜台或绿宝石");
	}
	void road(String name,int... v){
		var path=new ArrayList<Point>();
		int x=v[0],z=v[1];
		sign(x,85,z,name+" → 守住道路");
		path.add(new Point(x,z));
		for(int i=2;i<v.length;i+=2)while(x!=v[i]||z!=v[i+1]){
			x+=Integer.signum(v[i]-x);z+=Integer.signum(v[i+1]-z);
			path.add(new Point(x,z));
		}
		for(int i=0;i<path.size();i++){
			var p=path.get(i);
			box(p.x-1,80,p.z-1,3,1,3,i%4==0?GRAVEL:COARSE_DIRT);
		}
		for(int i=0;i<path.size();i+=4){
			var p=path.get(i);
			set(p.x,80,p.z,SHROOMLIGHT);
		}
		lanes.add(path);
	}
	void lantern(int x,int z){
		box(x,81,z,1,3,1,DARK_OAK_FENCE);
		set(x,84,z,LANTERN);
	}
	void tree(int x,int z,int h){
		for(int j=0;j<4;j++){
			int r=2-j/2;
			Material leaves=switch(Math.floorMod(x+z,5)){
				case 0->AZALEA_LEAVES;
				case 1->FLOWERING_AZALEA_LEAVES;
				case 2->OAK_LEAVES;
				default->SPRUCE_LEAVES;
			};
			var data=(org.bukkit.block.data.type.Leaves)leaves.createBlockData();
			data.setPersistent(true);
			for(int dx=-r;dx<=r;dx++)for(int dz=-r;dz<=r;dz++)
				if(dx*dx+dz*dz<=r*r+1)w.getBlockAt(x+dx,Y+h-3+j,z+dz).setBlockData(data,false);
		}
		box(x,Y,z,1,h,1,SPRUCE_LOG);
	}
	void house(int x,int z,Material timber,Material roof){
		box(x-5,Y,z-4,11,5,9,timber);
		box(x-4,Y,z-3,9,4,7,AIR);
		for(int i:new int[]{-1,1})for(int j:new int[]{-1,1}){
			box(x+5*i,Y,z+4*j,1,6,1,SPRUCE_LOG);
			box(x+3*i,83,z+4*j,1,2,1,SHROOMLIGHT);
		}
		box(x,Y,z-4,1,3,1,AIR);
		for(int j:new int[]{-1,1}) {
			for(int i:new int[]{-2,2}){
				box(x+5*j,83,z+i,1,2,1,SHROOMLIGHT);
				set(x+6*j,82,z+i,SPRUCE_TRAPDOOR);
			}
			set(x+2*j,82,z-5,LANTERN);
		}
		for(int i=-6;i<=6;i++){
			int top=90-Math.abs(i);
			box(x+i,top,z-5,1,1,11,roof);
			if(top>86)box(x+i,86,z-4,1,top-86,9,timber);
		}
		box(x+3,86,z+2,1,6,1,BRICKS);
		set(x,88,z-4,SHROOMLIGHT);
	}
}
