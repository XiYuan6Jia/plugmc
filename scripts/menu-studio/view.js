'use strict';
const $ = s=>document.querySelector(s);
const esc = s=>String(s??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const icons={
  undo:'M9 4 3 10l6 6M4 10h10a6 6 0 0 1 0 12',redo:'M15 4l6 6-6 6m5-6H10a6 6 0 0 0 0 12',
  left:'m14 6-6 6 6 6',right:'m9 6 6 6-6 6',down:'m6 9 6 6 6-6',
  tree:'M4 3h6v6H4zM5 9v9h8m0-3h7v6h-7zM5 6h8m0-3h7v6h-7z',
  flow:'M9 2h6v6H9zM12 8v4m-7 4v-4h14v4M2 16h6v6H2zM16 16h6v6h-6z',
  terminal:'m4 6 6 6-6 6m9 0h7',grid:'M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z',
  search:'M18 10A7.5 7.5 0 1 1 3 10a7.5 7.5 0 1 1 15 0M16 16l5 5',
  import:'M3 15v5h18v-5M12 3v12m-5-5 5 5 5-5',export:'M3 15v5h18v-5M12 15V3M7 8l5-5 5 5',
  plus:'M5 12h14M12 5v14',minus:'M5 12h14',close:'M6 6l12 12M6 18 18 6',
  file:'M5 2h9l5 5v15H5zM14 2v6h5M9 12h6M9 16h5',check:'m4 12 5 5L20 6',
  shop:'M2 10l3-7h14l3 7a3 3 0 0 1-5 2 3 3 0 0 1-5 0 3 3 0 0 1-5 0 3 3 0 0 1-5-2zM4 13v8h16v-8m-11 8v-5h6v5',
  coin:'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M8 8h6a2 2 0 0 1 0 4h-4a2 2 0 0 0 0 4h6M12 6v2m0 8v2',
  box:'M3 7l9-5 9 5v10l-9 5-9-5zM3 7l9 5 9-5M12 12v10M8 5l9 5',
  chart:'M3 3v18h18M7 15l5-6 4 3 5-7',mail:'M2 5h20v14H2zM2 6l10 7L22 6',
  swap:'M3 8h17l-4-4m5 12H4l4 4',bank:'m2 9 10-6 10 6zM5 12v5m5-5v5m4-5v5m5-5v5M2 21h20',
  world:'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M2 12h20M12 2q-9 10 0 20 9-10 0-20',
  people:'M14 8a4 4 0 1 1-8 0 4 4 0 1 1 8 0M2 21a8 7 0 0 1 16 0M17 5q6 4 0 7m2 3 3 5',
  hammer:'m3 19 10-10 2 2L5 21zM8 6l5-5 10 10-5 5zM12 21h10',
  sliders:'M3 6h5m4 0h9M3 17h11m4 0h3M8 3h4v6H8zm6 11h4v6h-4z',
  copy:'M8 8h13v13H8zM4 15H3V3h12v1',trash:'M3 6h18M9 6V3h6v3M6 6l1 15h10l1-15M10 10v7m4-7v7',
  star:'m12 2 3 6 7 1-5 5 1 7-6-3-6 3 1-7-5-5 7-1z',home:'M2 11 12 2l10 9m-17-2v12h5v-7h4v7h5V9',
  layers:'m2 7 10-5 10 5-10 5zM2 12l10 5 10-5M2 17l10 5 10-5',
  lock:'M5 10h14v11H5zM8 10V7a4 4 0 0 1 8 0v3M12 14v3',
  link:'M9 14l6-6M7 10 4 13a5 5 0 0 0 7 7l3-3m-4-10 3-3a5 5 0 0 1 7 7l-3 3',
  calendar:'M4 5h16v16H4zM8 3v4m8-4v4M4 10h16m-11 5 2 2 4-4'
};
const icon=name=>'<svg class="ico" viewBox="0 0 24 24" aria-hidden="true"><path d="'+icons[name]+'"/></svg>';
const btn=(act,id,text='',glyph='',cls='',title='')=>'<button type="button" data-do="'+act+'" data-id="'+esc(id)+'" class="'+cls+'" title="'+esc(title||text)+'">'+(glyph?icon(glyph):'')+esc(text)+'</button>';
document.querySelectorAll('[data-icon]').forEach(el=>el.insertAdjacentHTML('afterbegin',icon(el.dataset.icon)));
const glyphs={main:'layers',economy:'coin',community:'people',world:'world',shop:'shop',afu:'box',market:'shop',auction:'hammer',stocks:'chart',order:'file',bank:'bank',vault:'box',trade:'swap',mail:'mail',baltop:'chart',daily:'calendar',balance:'coin',ecoAdmin:'sliders',homes:'home',admin:'lock',news:'file',festival:'star',hub:'home',bulletin:'mail',arcade:'grid',train:'swap',mega:'world',games:'grid'};
function badge(key) {
  const name=glyphs[key] || (key?'layers':'terminal');
  const tone=['shop','swap','mail','home','people'].includes(name)?'blue':
    ['box','hammer','star','calendar'].includes(name)?'orange':
    ['file','sliders','lock','world','grid'].includes(name)?'violet':'teal';
  return '<span class="badge '+tone+'">'+icon(name)+'</span>';
}

const base=Model.normalize(CATALOG);
const revision=CATALOG.revision, storage='plugmc-menu-v1-'+revision;
let graph=Model.copy(base), current='economy', selected='economy-19', trail=['main','economy'];
let treeMode=true, flow=true, zoom=100, open=new Set(['main','main/economy']);
let undo=[], redo=[], drag='', timer, issues, changes, saved=true;
const page=id=>graph.pages.find(p=>p.id===id);
const edge=id=>graph.links.find(e=>e.id===id);
const entries=parent=>graph.links.filter(e=>e.parent===parent).sort((a,b)=>(a.slot??-1)-(b.slot??-1));
const label=id=>id==='*'?'按来路返回':page(id)?.title || '无';
const unique=()=>'new-'+crypto.randomUUID();
const num=s=>s===null?'动态':'#'+s;
function toast(msg) {
  clearTimeout(timer); $('#toast').hidden=false; $('#toast').textContent=msg;
  timer=setTimeout(()=>$('#toast').hidden=true,3400);
}
function persist() {
  try { localStorage.setItem(storage,JSON.stringify(graph)); saved=true; }
  catch { saved=false; }
  StudioSync.edited();
}
try {
  const raw=localStorage.getItem(storage);
  if (raw) graph=Model.normalize(JSON.parse(raw));
} catch { saved=false; }
function snapshot() { return {graph:Model.copy(graph),current,selected,trail:[...trail]}; }
function change(fn) {
  undo.push(snapshot()); if (undo.length>80) undo.shift();
  redo=[]; fn(); persist(); render();
}
function reverse(from,to) {
  if (!from.length) return;
  to.push(snapshot());
  ({graph,current,selected,trail}=from.pop());
  persist(); render();
}
function visit(id,pick='',path) {
  current=id; selected=pick;
  trail=path||Model.paths(graph).get(id)||[id];
  trail.forEach((_,i)=>open.add(trail.slice(0,i+1).join('/')));
}
function go(id,pick='',path) {
  visit(id,pick,path); render(); $('#canvas').scrollTop=0;
  $('#tree .here')?.scrollIntoView({block:'nearest'});
  if (pick) $('#stage .selected')?.scrollIntoView({block:'nearest'});
}
function render() { redrawWithoutFields(); renderFields(); }
function redrawWithoutFields() {
  if (!page(current)) visit('main');
  if (edge(selected)?.parent!==current) selected='';
  issues=Model.issues(graph,base);
  changes=Model.changes(base,graph);
  $('#save').textContent=saved?(changes.length?'草稿已存本机':'v18 · 全权限参考'):'未保存，请导出';
  $('#save').title='参考布局，非实时读取。动态列表及部分条件操作已合并，点击变更查看范围。';
  $('#save').className=saved?'':'warn';
  $('#review').innerHTML=icon('file')+'变更 '+changes.length+(issues.length?' · '+issues.length+' 提醒':'');
  $('#review').classList.toggle('warn',!!issues.length);
  $('[data-do=undo]').disabled=!undo.length; $('[data-do=redo]').disabled=!redo.length;
  for (const [k,v] of Object.entries({flow,grid:!flow,tree:treeMode,commands:!treeMode})) $('[data-do='+k+']').classList.toggle('active',v);
  $('#crumb').innerHTML=trail.map((id,i)=>btn('crumb',i,label(id))).join(icon('right'));
  $('#crumb').scrollLeft=$('#crumb').scrollWidth;
  $('[data-do=up]').disabled=trail.length<2;
  $('#counts').innerHTML=icon('layers')+graph.pages.length+' 个页面　'+graph.links.length+' 个入口';
  renderTree(); renderStage();
}
function renderTree() {
  const q=$('#search').value.trim().toLowerCase();
  const matches=(...s)=>s.join(' ').toLowerCase().includes(q);
  const tree=$('#tree');
  if (!treeMode) {
    tree.innerHTML='<h4>插件声明 · '+CATALOG.commands.length+' 条</h4>'+CATALOG.commands.filter(c=>matches(c.label,c.cmd,c.plugin,c.aliases,c.usage)).map(c=>{
      const related=Model.references(graph,c);
      return '<details class="command"><summary><strong>'+esc(c.cmd)+'</strong><small>'+esc(c.plugin)+' · '+related.length+' 处关联</small></summary>'+
        '<p>'+esc(c.label)+'</p><code>'+esc(c.usage)+'</code>'+
        related.map(x=>x.parent?btn('locate',x.id,label(x.parent)+' › '+x.label,'link','result'):btn('page',x.id,x.title,'layers','result')).join('')+
        btn('command',c.cmd,'添加到当前页','plus','result')+'</details>';
    }).join('');
    return;
  }
  if (q) {
    tree.innerHTML='<h4>页面与入口</h4>'+graph.pages.filter(p=>matches(p.title,p.cmd,p.source.split('/')[1])).map(p=>btn('page',p.id,p.title+' '+p.cmd,'layers','result')).join('')+
      graph.links.filter(e=>matches(e.label,e.cmd,e.action,e.permission)).map(e=>btn('locate',e.id,label(e.parent)+' › '+e.label+' '+e.cmd,'link','result')).join('');
    return;
  }
  function branch(path,via) {
    const id=path.at(-1), key=path.join('/');
    // Multiple slots often open a single parameterized page, e.g. shop categories.
    const groups=new Map();
    for (const e of entries(id).filter(e=>e.target)) {
      if (!groups.has(e.target)) groups.set(e.target,[]);
      groups.get(e.target).push(e);
    }
    const children=[...groups.values()].map(group=>group.length===1?group[0]:
      {target:group[0].target,label:label(group[0].target)+' × '+group.length});
    const loop=path.indexOf(id)<path.length-1, expandable=children.length&&!loop, show=expandable&&open.has(key);
    return '<div class="row '+(trail.join('/')===key?'here':'')+'" data-drop="'+id+'" style="--level:'+(path.length-1)+'">'+
      (expandable?btn('fold',key,'',show?'down':'right','','展开或折叠'):'<span class="space"></span>')+
      '<button data-do="branch" data-id="'+key+'" title="'+esc(label(id))+'">'+icon(loop?'link':glyphs[id]||'layers')+
      '<span>'+esc(via?.label||label(id))+'</span>'+(children.length&&!loop?'<small>'+children.length+'</small>':'')+'</button></div>'+
      (show?children.map(e=>branch([...path,e.target],e)).join(''):'');
  }
  const reachable=Model.paths(graph);
  const other=graph.pages.filter(p=>!reachable.has(p.id));
  tree.innerHTML='<h4>菜单层级 '+btn('collapse','','','layers','','收起全部')+'</h4>'+branch(['main'])+
    (other.length?'<h4>独立与未连接页面</h4>'+other.map(p=>branch([p.id])).join(''):'');
}
function renderStage() {
  const p=page(current),list=entries(current);
  const stage=$('#stage');
  const directory=flow && list.length>0 && list.length<=6 && list.every(e=>e.target);
  stage.classList.toggle('directory',directory);
  $('#hint').innerHTML=icon('swap')+(flow?'拖到左侧页面移动入口，点箭头进入下级':'拖动换位，点空槽添加入口 · 动态内容以源码为准');
  const head='<div class="root '+(!selected?'selected':'')+'"><button data-do="inspect">'+badge(current)+'<span><strong>'+esc(p.title)+'</strong><small>'+esc(p.cmd||p.source.split('/')[1]||'新页面')+'</small></span></button>'+
    btn('add','','添加','plus','add','添加页面或按钮')+'</div>';
  function tile(e,compact=false) {
    const materials={CHEST:'box',ENDER_PEARL:'world',PLAYER_HEAD:'people',COMPARATOR:'sliders',GOLD_INGOT:'coin'};
    const id=glyphs[e.target]?e.target:(glyphs[e.action]?e.action:materials[e.material]||e.target);
    const children=directory?entries(e.target):[];
    const detail=directory?children.length+' 个入口':e.note.startsWith('规划中')?'规划中':e.cmd||page(e.target)?.cmd||e.action||'打开页面';
    const summary=children.length?'<details class="subitems"><summary>查看内容</summary><div>'+children.map(child=>
      btn('child',child.id,child.label,'','',child.note||child.cmd||child.action||child.label)).join('')+'</div></details>':'';
    const changed=changes.some(c=>c.after===e);
    return '<div class="tile '+(e.id===selected?'selected ':'')+(changed?'modified':'')+'" draggable="true" data-edge="'+e.id+'" title="'+esc(e.label+' · '+detail+' · '+num(e.slot))+'">'+
      '<button data-do="pick" data-id="'+e.id+'">'+badge(id)+(compact?'<span class="shortName">'+esc(e.label)+'</span>':'<span class="name"><strong>'+esc(e.label)+'</strong><small>'+esc(detail)+'</small></span>')+
      '<small class="slot">'+num(e.slot)+'</small></button>'+
      (e.target&&!compact?btn('enter',e.id,directory?'进入':'','right','enter','进入 '+label(e.target)):'')+summary+'</div>';
  }
  let content;
  if (flow) {
    content='<div class="branches">'+list.map(e=>tile(e)).join('')+'</div>';
  } else {
    const cells=Array.from({length:p.rows*9},(_,s)=>{
      const items=list.filter(e=>e.slot===s);
      const nav=p.back && s===p.backSlot?'返回':s===p.closeSlot?'关闭':'';
      const reserved=Model.reserved(p.id,s);
      return '<div class="cell" data-slot="'+s+'">'+items.map(e=>tile(e,true)).join('')+
        (items.length?'':nav?btn('inspect','',nav,'','navslot'):reserved?btn('empty',s,reserved,'','reserved','参考占位 · 新增后请核对动态逻辑'):btn('empty',s,String(s),'','','添加到槽位 '+s))+'</div>';
    });
    const dynamic=list.filter(e=>e.slot===null);
    content='<div class="chest">'+cells.join('')+'</div>'+
      (dynamic.length?'<h4>动态 / 合并展示的操作</h4><div class="loose">'+dynamic.map(e=>tile(e)).join('')+'</div>':'');
  }
  stage.innerHTML=head+(list.length||!flow?content:'<div class="empty">暂无已映射入口，可添加页面、指令或动作。</div>')+
    '<div class="return">'+(p.back?btn('back','','返回 · '+label(p.back),'undo'):'')+
    btn('inspect','','页面设置','sliders')+'</div>';
  stage.style.zoom=zoom+'%'; $('#zoom').textContent=zoom+'%';
}
