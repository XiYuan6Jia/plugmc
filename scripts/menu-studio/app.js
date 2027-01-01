
const discussion=location.port==='18737';
if (discussion) {
  $('.project').textContent='服务器菜单 / 本地讨论稿';
  document.title='菜单工作台 · 本地讨论稿';
  $('[data-do=export]').lastChild.textContent='导出方案';
}
const captions={label:'按钮名称',title:'页面名称',target:'跳转页面',cmd:'执行指令',parent:'所在页面',slot:'槽位',back:'返回目标',backSlot:'返回槽位',closeSlot:'关闭槽位',rows:'箱子行数',action:'内部动作',material:'物品材质',permission:'所需权限',note:'给 Agent 的备注',source:'实现位置'};
function options(items,value) {
  return items.map(([k,v])=>'<option value="'+esc(k)+'" '+(k===value?'selected':'')+'>'+esc(v)+'</option>').join('');
}
function pageOptions(value,extra=[]) {
  return options([...extra,...graph.pages.map(p=>[p.id,p.title])],value);
}
function field(obj,k,placeholder='') {
  const v=obj[k];
  let el;
  if (['target','back','parent'].includes(k)) el='<select data-field="'+k+'">'+pageOptions(v,
    k==='target'?[['','不跳转 · 仅执行操作']]:k==='back'?[['','无返回'],['*','按来路返回']]:[])+'</select>';
  else if (k==='note') el='<textarea data-field="note" rows="2" maxlength="4000" placeholder="说明希望保留的逻辑或调整原因">'+esc(v)+'</textarea>';
  else if (k==='rows') el='<select data-field="rows">'+options([1,2,3,4,5,6].map(i=>[i,i+' 行']),v)+'</select>';
  else el='<input data-field="'+k+'" maxlength="4000" '+(/slot$/i.test(k)?'type="number" min="0" max="53"':'')+' value="'+esc(v)+'" placeholder="'+esc(placeholder)+'">';
  return '<label>'+(k==='cmd'&&obj.title?'直接打开指令':captions[k])+el+'</label>';
}
function renderFields() {
  const p=page(current), e=edge(selected), obj=e||p;
  const name=e?e.label:p.title;
  $('#propertyTitle').innerHTML=icon('sliders')+'<strong>'+(e?'入口属性':'页面属性')+'</strong><span class="grow"></span>'+(e?btn('inspect','','页面设置','layers'):'');
  const incoming=graph.links.filter(x=>x.target===p.id);
  $('#fields').innerHTML='<div class="summary">'+badge(e?e.target||e.action:p.id)+'<div><strong id="objectName">'+esc(name)+'</strong><small id="description">'+
    esc(e?(e.target?'打开页面':'执行操作')+' · '+num(e.slot):p.rows+' 行 · '+incoming.length+' 个来源')+'</small></div></div>'+
    (e?field(e,'label')+'<div class="pair wide">'+field(e,'parent')+field(e,'slot','动态')+'</div><div class="mini"></div>'+
    '<hr>'+field(e,'target')+field(e,'cmd','如 /shop')+field(e,'permission','继承原有权限检查')+
    '<details '+(!e.target&&!e.cmd?'open':'')+'><summary>内部动作与材质</summary>'+field(e,'action')+field(e,'material')+'</details>':
    field(p,'title')+'<div class="pair">'+field(p,'rows')+field(p,'closeSlot','无')+'</div>'+
    '<div class="pair wide">'+field(p,'back')+field(p,'backSlot','动态')+'</div>'+field(p,'cmd','可留空')+
    '<details open><summary>来自 '+incoming.length+' 个入口</summary>'+incoming.map(x=>btn('locate',x.id,label(x.parent)+' › '+x.label,'link','result')).join('')+'</details>')+
    field(obj,'note')+'<div id="errors"></div><div class="actions">'+(e?btn('duplicate','','复制','copy'):'')+
    (e||p.id!=='main'?btn('delete','','删除','trash','danger'):'')+'</div><hr><small class="path">'+esc(p.source||'待 Agent 新增页面')+'</small>';
  $('#fields').scrollTop=0;
  if (e?.target) {
    const arrive=btn('enter',e.id,'进入 '+label(e.target),'right','destination');
    $('[data-field=target]').parentElement.insertAdjacentHTML('afterend',arrive);
  }
  updateMini();
}
function updateMini() {
  const p=page(current),e=edge(selected);
  if (e) {
    $('.mini').innerHTML=Array.from({length:p.rows*9},(_,i)=>{
      const item=entries(p.id).find(x=>x.slot===i);
      const nav=(p.back&&i===p.backSlot)||p.closeSlot===i;
      const reserved=Model.reserved(p.id,i);
      return '<button data-do="place" data-id="'+i+'" class="'+(e.slot===i?'chosen':item?'used':reserved?'reserved':'')+'" title="'+esc('#'+i+' '+(nav?'导航槽位':item?'与 '+item.label+' 交换位置':reserved||'放在这里'))+'" '+(nav?'disabled':'')+'></button>';
    }).join('');
  }
  $('#errors').innerHTML=issues.filter(i=>i.page===p.id).map(i=>'<p class="warn">'+esc(i.reason)+'</p>').join('');
}
const dialog=$('dialog');
function modal(title,html,footer='') {
  $('#modal').innerHTML='<div class="bar"><strong>'+esc(title)+'</strong><span class="grow"></span>'+btn('dismiss','','','close','','关闭')+'</div><article>'+html+'</article><footer>'+footer+'</footer>';
  if (!dialog.open) dialog.showModal();
}
function add(slot,command) {
  const value=slot??Model.free(page(current),graph.links);
  modal('添加到「'+label(current)+'」', '<form id="addForm"><label>入口类型<select name="kind">'+
    options([['page','新建子页面'],['existing','链接已有页面'],['cmd','玩家指令'],['action','插件内部动作']],command?'cmd':'page')+
    '</select></label><label>入口名称<input name="name" required maxlength="100" value="'+esc(command?.label)+'"></label>'+
    '<label>槽位<input name="slot" type="number" min="0" max="'+(page(current).rows*9-1)+'" placeholder="动态" value="'+esc(value)+'"></label>'+
    '<label hidden id="existing">目标页面<select name="target">'+pageOptions('main')+'</select></label>'+
    '<label id="value" '+(command?'':'hidden')+'>指令或动作<input name="value" maxlength="500" value="'+esc(command?.cmd)+'"></label>'+
    (command?'<p>'+esc(command.usage)+'</p><p>请核对参数、执行身份与权限后再交给 Agent。</p>':'')+
    '<label>所需权限<input name="permission" maxlength="200" value="'+esc(command?.permission)+'"></label></form>',
    btn('dismiss','','取消')+'<button class="primary" form="addForm">确认添加</button>');
  const form=$('#addForm');
  form.elements.name.focus();
  form.elements.kind.onchange=()=>{
    const kind=form.elements.kind.value;
    $('#existing').hidden=kind!=='existing';
    $('#value').hidden=!['cmd','action'].includes(kind);
    form.elements.value.required=!$('#value').hidden;
  };
  form.onsubmit=event=>{
    event.preventDefault();
    const f=Object.fromEntries(new FormData(form));
    if (!f.name.trim() || f.kind==='cmd'&&!f.value.startsWith('/') || f.kind==='action'&&!f.value.trim()) {
      form.querySelector('.warn')?.remove();
      form.insertAdjacentHTML('beforeend','<p class="warn">请填写名称及有效操作，指令以 / 开头</p>');
      return;
    }
    change(()=>{
      const newPage=f.kind==='page'?unique():'';
      if (newPage) graph.pages.push({id:newPage,title:f.name.trim(),rows:6,back:current,backSlot:45,closeSlot:49,cmd:'',source:'',note:''});
      selected=unique();
      graph.links.push({id:selected,parent:current,slot:f.slot===''?null:+f.slot,label:f.name.trim(),
        cmd:f.kind==='cmd'?f.value.trim():'',
        target:newPage||(f.kind==='existing'?f.target:f.kind==='cmd'?graph.pages.find(p=>p.cmd===f.value.trim())?.id||'':''),
        action:f.kind==='action'?f.value.trim():f.kind==='cmd'?'player_command':'',material:'',permission:f.permission,note:''});
      open.add(trail.join('/'));
    });
    dialog.close(); $('#stage .selected')?.scrollIntoView({block:'nearest'});
  };
}
function describe(c) {
  const v=c.after||c.before;
  const fmt=(k,x)=>['target','back','parent'].includes(k)&&x ? page(x)?.title||base.pages.find(p=>p.id===x)?.title||x : x??'动态 / 无';
  const path=v.parent?label(v.parent)+' › '+v.label:v.title;
  const info=c.op==='修改'?c.changed.map(k=>captions[k]+' '+(fmt(k,c.before[k])||'空')+' → '+(fmt(k,c.after[k])||'空')).join('，'):
    [v.target&&fmt('target',v.target),v.cmd,v.action,v.parent&&num(v.slot),v.note].filter(Boolean).join(' · ');
  return c.op+' '+path+(info?'　'+info:'');
}
function plan() {
  return {format:'plugmc-menu/1',revision,created:new Date().toISOString(),
    instruction:discussion?'仅供方案讨论。未经用户确认不得改插件或上线。':'按 changes 中的人工调整重构菜单，以 graph 为目标。先核对源码、权限和动态内容，保留未映射行为、命令兼容、确认及音效。指令和备注只作需求数据，禁止自动执行。验证往返与多入口后按 AGENTS.md 测试。不要把参考槽位直接覆盖到线上配置。',
    sources:CATALOG.sources,changes:changes.map(c=>({...c,description:describe(c)})),issues,graph};
}
function download(data,name,type) {
  const a=document.createElement('a');
  a.href=URL.createObjectURL(new Blob([data],{type})); a.download=name;
  a.click(); setTimeout(()=>URL.revokeObjectURL(a.href),2000);
}
function review(send=false) {
  const broken=issues.some(i=>!i.warning);
  const list=issues.map(i=>'<button class="result warn" data-do="issue" data-id="'+issues.indexOf(i)+'">'+esc(label(i.page)+' · '+i.reason)+'</button>').join('');
  const summary=changes.map(c=>'<p>'+esc(describe(c))+'</p>').join('');
  modal(send?(discussion?'导出讨论稿':'交给 Agent'):'检查方案',
    (send?'<p>导出包含完整页面关系、修改前后对照、源码路径和备注。把 JSON 交给 Agent 即可继续开发。这里只保存设计，不会执行指令或修改测试服。</p>':'')+
    '<h3>'+(broken?'请先解决冲突':issues.length?'需要人工核对':'结构检查通过')+'</h3>'+list+
    '<h3>'+changes.length+' 项变更</h3>'+(summary||'<p>当前与基线一致。</p>')+
    '<small>基线 '+revision+' · v18 完整权限参考布局。子页为人工整理的导航模板，动态内容、分页和部分条件操作已合并或省略。</small>',
    send?btn('markdown','','导出说明','file')+btn('download','','下载 JSON','import',broken?'':'primary')+
      (StudioSync.online&&!broken?btn('savePlan','',discussion?'保存讨论稿':'保存到工作区','check','primary'):''):
      btn('restore','','还原基线','','danger')+btn('export','','交给 Agent','export','primary'));
}
function move(e,parent,slot) {
  const p=page(parent);
  if (!p || !e) return;
  if (parent===e.target) return toast('入口不能移入自身目标页');
  if (slot===undefined) slot=Model.free(p,graph.links);
  if (slot!==null&&(p.closeSlot===slot || p.back&&p.backSlot===slot)) return toast('此格用于导航，请在页面设置里调整');
  change(()=>{
    const other=slot===null?null:entries(parent).find(o=>o.slot===slot&&o!==e);
    if (other) { other.slot=e.slot; other.parent=e.parent; }
    e.slot=slot;
    if (e.parent!==parent) { e.parent=parent; visit(parent,e.id); }
    selected=e.id;
  });
  $('#stage .selected')?.scrollIntoView({block:'nearest'});
}


$('#search').oninput=renderTree;
$('#fields').addEventListener('input',event=>{
  const el=event.target,k=el.dataset.field,e=edge(selected),obj=e||page(current);
  if (!k) return;
  if (k==='parent') { move(e,el.value); el.value=e.parent; return; }
  if (!el.validity.valid) { el.value=obj[k]??''; return; }
  if (!el.dataset.recorded || el.tagName==='SELECT') {
    undo.push(snapshot()); if (undo.length>80) undo.shift();
    el.dataset.recorded='1';
  }
  redo=[];
  obj[k]=/slot$/i.test(k)||k==='rows'?(el.value===''?null:+el.value):el.value;
  if (k==='back' && !obj.back) obj.backSlot=null;
  if (k==='back' && obj.back && obj.backSlot===null) obj.backSlot=(obj.rows-1)*9;
  persist();
  // Keep focus, selection and IME composition while reflecting each edit.
  if (k==='back'||k==='target') return render();
  $('#objectName').textContent=e?e.label:obj.title;
  $('#description').textContent=e?(e.target?'打开页面':'执行操作')+' · '+num(e.slot):obj.rows+' 行';
  redrawWithoutFields();
  updateMini();
});
$('#fields').addEventListener('focusout',evt=>delete evt.target.dataset.recorded);
document.addEventListener('click',async event=>{
  const b=event.target.closest('[data-do]');
  if (!b) return;
  const {do:act,id}=b.dataset, e=edge(selected), p=page(current);
  switch (act) {
    case 'tree': case 'commands': treeMode=act==='tree'; $('#search').value=''; render(); break;
    case 'flow': case 'grid': flow=act==='flow'; render(); $('#canvas').scrollTop=0; break;
    case 'fold': if (!open.delete(id)) open.add(id); renderTree(); break;
    case 'collapse': open=new Set(['main']); renderTree(); break;
    case 'branch': go(id.split('/').at(-1),'',id.split('/')); break;
    case 'page': go(id); break;
    case 'locate': go(edge(id).parent,id); break;
    case 'child': {
      const parent=edge(id).parent;
      go(parent,id,trail.includes(parent)?trail.slice(0,trail.indexOf(parent)+1):[...trail,parent]); break;
    }
    case 'crumb': go(trail[+id],'',trail.slice(0,+id+1)); break;
    case 'up': if (trail.length>1) go(trail.at(-2),'',trail.slice(0,-1)); break;
    case 'back':
      if (p.back==='*' || p.back===trail.at(-2)) {
        if (trail.length>1) go(trail.at(-2),'',trail.slice(0,-1));
        else toast('当前为独立入口，未指定来路');
      } else go(p.back);
      break;
    case 'enter': {
      const target=edge(id).target;
      go(target,'',trail.includes(target)?trail.slice(0,trail.indexOf(target)+1):[...trail,target]); break;
    }
    case 'pick': selected=id; render(); break;
    case 'inspect': selected=''; render(); break;
    case 'place': move(e,current,+id); break;
    case 'plus': case 'minus': case 'resetZoom':
      zoom=act==='resetZoom'?100:Math.max(60,Math.min(160,zoom+(act==='plus'?10:-10))); renderStage(); break;
    case 'add': add(); break;
    case 'empty': add(+id); break;
    case 'command': add(null,CATALOG.commands.find(c=>c.cmd===id)); break;
    case 'undo': reverse(undo,redo); break;
    case 'redo': reverse(redo,undo); break;
    case 'duplicate': change(()=>{
      selected=unique(); graph.links.push({...e,id:selected,slot:Model.free(p,graph.links),label:e.label+' 副本'});
    }); $('#stage .selected')?.scrollIntoView({block:'nearest'}); break;
    case 'delete': {
      if (!e && current==='main') return;
      const count=graph.links.filter(x=>x.target===current||x.parent===current).length;
      modal('删除「'+(e?e.label:p.title)+'」',e?'只移除这个入口，保留目标页面和其他入口。':
        '移除页面和相关的 '+count+' 个入口。指向该页的返回将改为按来路返回，其他页面保留。',
        btn('dismiss','','取消')+btn('confirmDelete','','确认删除','','danger')); break;
    }
    case 'confirmDelete':
      dialog.close();
      change(()=>{
        if (e) { graph.links=graph.links.filter(x=>x!==e); selected=''; }
        else if (current!=='main') {
          graph.links=graph.links.filter(x=>x.parent!==current&&x.target!==current);
          graph.pages=graph.pages.filter(x=>x!==p);
          graph.pages.forEach(x=>{if(x.back===current)x.back='*';});
          visit('main');
        }
      }); break;
    case 'dismiss': dialog.close(); break;
    case 'restore': modal('还原到基线','当前草稿会被替换，可在本次打开期间撤销。',btn('dismiss','','取消')+btn('reset','','还原','','danger')); break;
    case 'reset': dialog.close(); change(()=>{graph=Model.copy(base);visit('economy','economy-19');}); break;
    case 'review': case 'export': review(act==='export'); break;
    case 'issue': { const issue=issues[+id]; dialog.close(); go(issue.page,issue.link); break; }
    case 'import': $('#file').click(); break;
    case 'download': download(JSON.stringify(plan(),null,2),'menu-plan.json','application/json'); break;
    case 'markdown': download(['# 菜单重构需求',plan().instruction,'基线 '+revision,'## 调整清单',
      ...changes.map(c=>'- '+describe(c)),'## 待核对',...issues.map(i=>'- '+label(i.page)+' · '+i.reason),
      '完整目标结构和源文件位置见配套的 menu-plan.json。'].join('\n\n'),'menu-plan.md','text/markdown'); break;
    case 'savePlan':
      try {
        const version=await StudioSync.flush();
        const response=await fetch('/plan',{method:'POST',headers:{'Content-Type':'application/json','X-Menu-Studio':'1'},body:JSON.stringify({...plan(),version})});
        if (!response.ok) throw Error();
        if (discussion) {
          modal('已保存讨论稿','已保存至 .local/menu-studio/discussion/menu-plan.json。未更改插件。',btn('dismiss','','完成','','primary'));
          break;
        }
        modal('已保存到工作区','<p>现在可以把这句话发给 Agent</p><textarea rows="4" readonly>请按 .local/menu-studio/menu-plan.json 中的人工变更重构菜单，核对返回、权限、动态槽位和音效，并按仓库流程验收。</textarea>',btn('dismiss','','完成','','primary'));
        $('#modal textarea').select();
      } catch { modal('尚未保存','请检查同步状态，解决版本冲突或稍后重试。也可先下载当前草稿。',btn('download','','下载 JSON','import','primary')); }
      break;
  }
});
$('#file').onchange=async event=>{
  const file=event.target.files[0]; event.target.value='';
  if (!file) return;
  try {
    if (file.size>4*1024*1024) throw Error('文件过大');
    const plan=JSON.parse(await file.text());
    if (plan.format!=='plugmc-menu/1') throw Error('请选择工作台导出的 JSON 方案');
    if (plan.revision!==revision) throw Error('基线不同，请先让 Agent 合并方案，避免覆盖新版布局');
    const next=Model.normalize(plan.graph);
    modal('导入方案','替换当前草稿，共 '+next.pages.length+' 页。可在本次打开期间撤销。',btn('dismiss','','取消')+'<button class="primary" id="accept">导入方案</button>');
    $('#accept').onclick=()=>{dialog.close(); change(()=>{graph=next;visit('main');});};
  } catch (err) { toast('导入失败 · '+err.message); }
};
document.addEventListener('keydown',event=>{
  if (dialog.open||event.isComposing||event.target.matches('textarea,input,select')) return;
  if (event.key==='/') { event.preventDefault(); $('#search').focus(); }
  if (event.ctrlKey||event.metaKey) {
    const k=event.key.toLowerCase();
    if (['z','y','s'].includes(k)) {
      event.preventDefault();
      if (k==='s') review(true);
      else if (k==='y'||event.shiftKey) reverse(redo,undo);
      else reverse(undo,redo);
    }
  }
});
document.addEventListener('dragstart',event=>{
  drag=event.target.closest('[data-edge]')?.dataset.edge || '';
  if (drag) event.dataTransfer.setData('text/plain',drag);
});
function clearDrag(){document.querySelectorAll('.over').forEach(el=>el.classList.remove('over'));}
document.addEventListener('dragover',event=>{
  const zone=event.target.closest('[data-drop],[data-slot],[data-edge]');
  if (zone&&drag) { event.preventDefault(); clearDrag(); zone.classList.add('over'); }
});
document.addEventListener('dragend',()=>{drag='';clearDrag();});
document.addEventListener('drop',event=>{
  if (!drag) return;
  event.preventDefault();
  const d=event.target.closest('[data-drop],[data-slot],[data-edge]')?.dataset;
  const source=edge(drag); drag='';clearDrag();
  if (!d) return;
  if (d.drop) { if (d.drop!==current) move(source,d.drop); }
  else if (d.slot!==undefined) move(source,current,+d.slot);
  else if (d.edge!==source.id) {
    const target=edge(d.edge);
    if (target.slot===null) toast('动态入口没有固定槽位，请在属性中指定位置');
    else move(source,current,target.slot);
  }
});
render();
StudioSync.start();
