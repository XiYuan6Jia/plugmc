package com.xiyuan.plugmc.ceremony;

import java.util.*;
import java.util.List;
import java.util.function.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.*;
import net.kyori.adventure.text.Component;
import static org.bukkit.Material.*;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static com.xiyuan.plugmc.ceremony.Ceremony.*;
import static com.xiyuan.plugmc.ceremony.Registry.*;

import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.event.inventory.*;

class Panel {
	final Ceremony app;
	final Player p;
	final Show s;
	final boolean test;
	Panel(Ceremony app,Player p,Show s){
		this.app=app;this.p=p;this.s=s;test=s!=app.db.gathering&&app.db.shows.get(s.id)!=s;
	}
	Panel(Panel d){this(d.app,d.p,d.s);}
	Desk desk(){return new Desk(app,p,s);}
	void home(){if(s==app.db.gathering){p.performCommand(admin(p)?"admin-menu":"ceremony guest");return;}if(admin(p))desk().home();else desk().guest();}
	void log(String action){app.log(s,p.getName(),action);}
	void success(String result){
		p.sendMessage(Component.text("✓ "+result,GREEN));
		if(s!=app.db.gathering&&admin(p))app.currentDesk(p).bar();
	}
	void cancelled(){
		p.sendMessage(Component.text("↩ 已取消本次操作",YELLOW));
		if(s!=app.db.gathering&&admin(p))app.currentDesk(p).bar();
	}
	void editable(){require(!s.closed(),"本场已结束");}
	void control(){
		require(admin(p)&&s.host.equals(id(p)),"仅本场主持人可操作");
		require(s.running(),"请先开始或继续本场活动");
	}
	String names(Collection<String> ids){
		return ids.isEmpty()?"待填写":String.join("、",ids.stream().map(app::name).toList());
	}
	boolean current(){
		return s==app.db.gathering||s==app.drills.getOrDefault(p.getUniqueId(),app.db.live());
	}
	static List<String> wrap(String str,int width){
		List<String> out=new ArrayList<>();
		for(String line:str.split("\n",-1)){
			StringBuilder buf=new StringBuilder(); int n=0;
			for(int cp:line.codePoints().toArray()){
				int w=cp<128?6:10;
				if(n+w>width){out.add(buf.toString());buf.setLength(0);n=0;}
				buf.appendCodePoint(cp);n+=w;
			}
			out.add(buf.toString());
		}
		return out;
	}
	final class Page implements InventoryHolder {
		final Inventory inv;
		final Map<Integer,Runnable> buttons=new HashMap<>();
		final boolean staff;
		long rev;
		boolean used,confirmation;
		void dismiss(){
			if(confirmation&&!used){
				used=true;
				cancelled();
			}
		}
		Page(String name){this(name,true);}
		Page(String name,boolean staff){
			this.staff=staff;
			inv=Bukkit.createInventory(this,54,Component.text((test?"彩排 · ":"")+name,DARK_GRAY));
		}
		@Override public Inventory getInventory(){return inv;}
		void b(int slot,Material type,String name,Runnable run,String... lore){
			ItemStack i=new ItemStack(type);
			i.editMeta(m->{
				m.displayName(Component.text(name,run==null?GOLD:AQUA).decoration(TextDecoration.ITALIC,false));
				m.lore(Arrays.stream(lore).flatMap(l->wrap(l,235).stream()).map(l->Component.text(l,GRAY).decoration(TextDecoration.ITALIC,false)).toList());
			});
			item(slot,i,run);
		}
		void item(int slot,ItemStack i,Runnable run){
			inv.setItem(slot,i);if(run!=null)buttons.put(slot,run);else buttons.remove(slot);
		}
		void show(Runnable back){
			if(back!=null)b(45,ARROW,"返回",back);
			b(53,BARRIER,"关闭",confirmation?Panel.this::cancelled:p::closeInventory);
			rev=s.revision;app.edits.remove(p.getUniqueId());p.openInventory(inv);
		}
		void click(Player who,int i){
			var action=buttons.get(i);
			if(used||who!=p||action==null)return;
			used=true;
			Bukkit.getScheduler().runTask(app,()->app.attempt(p,()->{
				if(p.getOpenInventory().getTopInventory().getHolder()!=this)return;
				p.closeInventory();
				require(!staff||admin(p),"需要典礼管理权限");
				if(!current()||staff&&rev!=s.revision){
					if(staff&&s!=app.db.gathering)app.currentDesk(p).stale();
					else p.sendMessage(Component.text("页面已过期，请重新打开",YELLOW).append(link("重新打开","")));
					return;
				}
				action.run();
			}));
		}
	}
	void confirm(String title,String detail,Runnable yes,Runnable back){
		var v=new Page("确认 · "+title);
		v.b(13,PAPER,title,null,detail);
		v.b(20,LIME_CONCRETE,"确认执行",yes,detail);
		Runnable cancel=()->{cancelled();back.run();};
		v.confirmation=true;
		v.b(24,RED_CONCRETE,"取消",cancel);v.show(cancel);
		p.sendMessage(Component.text("⌛ 等待确认 · "+title+"，尚未执行",YELLOW));
	}
	void ask(String question,Consumer<String> next){
		long rev=s.revision;
		app.edits.put(p.getUniqueId(),raw->{
			require(admin(p)&&current()&&rev==s.revision,"编辑已失效");next.accept(raw);
		});
		p.sendMessage(Component.text(question+" · 下一条聊天仅作输入，发送「取消」退出",YELLOW));
	}
	void list(String title,List<String> ids,Function<String,String> labels,Consumer<String> select,int start,Runnable back){
		var v=new Page(title);
		if(ids.isEmpty())v.b(22,PAPER,"暂时没有可选项目",null);
		for(int i=start;i<Math.min(start+36,ids.size());i++){
			String k=ids.get(i);var lines=labels.apply(k).split("\n");
			v.b(i-start+9,PAPER,lines[0],()->select.accept(k),Arrays.copyOfRange(lines,1,lines.length));
		}
		if(start>0)v.b(47,FEATHER,"上一页",()->list(title,ids,labels,select,start-36,back));
		if(ids.size()>start+36)v.b(51,FEATHER,"下一页",()->list(title,ids,labels,select,start+36,back));
		v.show(back);
	}
	void people(String title,Consumer<String> pick,Runnable back){
		list(title,app.people(),app::name,pick,0,back);
	}
}
