// Local menu design only. No command from a menu is executed.
const fs=require('node:fs');
const {join}=require('node:path');
const {runInNewContext}=require('node:vm');
const src=['catalog.js','model.js'].map(f=>fs.readFileSync(join(__dirname,f),'utf8')).join('\n');
const {Model,CATALOG}=runInNewContext(src+'\n;({Model,CATALOG})');
const base=Model.normalize(CATALOG);
const print=obj=>console.log(JSON.stringify(obj,null,2));
const read=f=>JSON.parse(fs.readFileSync(f==='-'?0:f,'utf8').replace(/^\uFEFF/,''));
const assert=(ok,message)=>{if(!ok)throw Error(message);};

function patch(graph, edits) {
  const next=Model.copy(graph);
  assert(Array.isArray(edits),'需要 edits 数组');
  for (const {type,id,remove,set} of edits) {
    assert(['pages','links'].includes(type) && typeof id==='string','需要 type 和 id');
    const list=next[type],index=list.findIndex(x=>x.id===id);
    if(remove) {
      assert(index>=0,'找不到 '+id);
      list.splice(index,1);
      continue;
    }
    assert(set&&Object.keys(set).every(k=>k!=='id'&&Object.hasOwn(base[type][0],k)),'更新字段无效 '+id);
    const defaults=type==='pages'
      ? {title:'',back:'*',rows:6,backSlot:45,closeSlot:49,cmd:'',note:'',source:''}
      : {parent:'',slot:null,label:'',target:'',cmd:'',action:'',permission:'',material:'',note:''};
    if(index<0)list.push({...defaults,id,...set});
    else Object.assign(list[index],set);
  }
  return Model.normalize(next);
}

function resolvePage(graph,key) {
  const found=graph.pages.filter(p=>p.id===key||p.title===key);
  assert(found.length===1,'页面不存在或重名，请用 ID 指定 '+key);
  return found[0];
}
function inspect(graph,key) {
  const p=resolvePage(graph,key);
  const slots=Array.from({length:p.rows*9},(_,i)=>Model.reserved(p.id,i)||'');
  if(p.back&&p.backSlot!==null)slots[p.backSlot]='返回';
  if(p.closeSlot!==null)slots[p.closeSlot]='关闭';
  const entries=graph.links.filter(e=>e.parent===p.id).sort((x,y)=>(x.slot??-1)-(y.slot??-1));
  for (const e of entries) if(e.slot!==null) slots[e.slot]=e.label;
  return {page:p, path:Model.paths(graph).get(p.id),incoming:graph.links.filter(e=>e.target===p.id).map(e=>e.id),
    grid:Array.from({length:p.rows},(_,i)=>slots.slice(9*i,9*i+9)),entries};
}

// Produce a portable, editable snapshot with its own localStorage namespace.
function preview(doc) {
  const text=f=>fs.readFileSync(join(__dirname,f),'utf8');
  const model=JSON.stringify({graph:doc.graph,view:doc.view}).replaceAll('<','\\u003c');
  const data='const snapshotData='+model+';';
  const view=text('view.js').replace("storage='plugmc-menu-v1-'+revision",
      "storage='plugmc-snapshot-"+doc.version+"-'+revision")
    .replace('graph=Model.copy(base)','graph=Model.normalize(snapshotData.graph)');
  const launch="visit(snapshotData.view.page||'main',snapshotData.view.selected||''); flow=snapshotData.view.mode!=='grid';render();";
  const scripts=[text('catalog.js'),text('model.js'),data,view,text('sync.js'),
    text('app.js').replace("const discussion=location.port==='18737';",'const discussion='+!!doc.discussion+';'),launch];
  return text('index.html')
    .replace('<link rel="stylesheet" href="style.css">',()=>'<style>'+text('style.css')+'</style>')
    .replace(/<script src="catalog.js".*<\/script>/,()=>scripts.map(s=>'<script>'+s.replace(/<\/script/gi,'<\\/script')+'</script>').join('\n'));
}

async function main(args) {
  const discussion=args.includes('--discussion');
  const [cmd,arg,mode,selected]=args.filter(a=>a!=='--discussion');
  if (!cmd||cmd==='--help') {
    console.log('node control.cjs [--discussion] status | read | page <id或名称> | search <词> | check | diff | apply <file或-> | focus <page> [grid|flow] [link] | history | restore <version> | export [file] | preview <html> | save');
    return;
  }
  const origin='http://127.0.0.1:'+(discussion?'18737':'18736');
  async function api(url,body) {
    const res=await fetch(origin+url,{headers:{Origin:origin,'X-Menu-Studio':'1','Content-Type':'application/json'},
      method:body?'POST':'GET',body:body?JSON.stringify(body):undefined,signal:AbortSignal.timeout(8000)});
    if(!res.ok)throw Error(res.status+' '+await res.text());
    if(res.status!==204)return res.json();
  }
  if(cmd==='status'||cmd==='history')return print(await api('/'+cmd));
  const doc=await api('/draft');
  const {version,revision}=doc;
  assert(revision===CATALOG.revision,'工作区与源码基线不一致');
  const graph=Model.normalize(doc.graph||base);
  const issues=Model.issues(graph,base);
  const changes=Model.changes(base,graph);
  if(cmd==='read')return print({...doc,graph});
  if(cmd==='preview') {
    assert(arg?.endsWith('.html'),'请指定新的 .html 文件名');
    fs.writeFileSync(arg,preview({...doc,graph}),{flag:'wx'});
    return print({version,file:arg});
  }
  if(cmd==='page')return print({version,...inspect(graph,arg||doc.view.page||'main')});
  if(cmd==='check') {
    const paths=Model.paths(graph);
    print({version,pages:graph.pages.length,entries:graph.links.length,changes:changes.length,
      independent:graph.pages.filter(p=>!paths.has(p.id)).map(p=>p.id),issues});
    if(issues.some(i=>!i.warning))process.exitCode=1;
    return;
  }
  if(cmd==='diff')return print({version,changes});
  if(cmd==='search') {
    const match=x=>JSON.stringify(x).toLowerCase().includes((arg||'').toLowerCase());
    return print({version,pages:graph.pages.filter(match),links:graph.links.filter(match),
      commands:CATALOG.commands.filter(match).map(c=>({...c,uses:Model.references(graph,c).map(e=>e.id)}))});
  }
  if(cmd==='export'||cmd==='save'){
    const plan={format:'plugmc-menu/1',version,revision,created:new Date().toISOString(),
      instruction:discussion?'仅供菜单方案讨论。请勿改动插件或上线。':'按人工变更核对源文件、权限、动态数据与返回逻辑。菜单命令仅作设计数据。',
      sources:CATALOG.sources,changes,issues,graph};
    if(cmd==='save') {
      assert(!issues.some(i=>!i.warning),'请先解决结构错误');
      await api('/plan',plan);
      return print({version,saved:discussion?'.local/menu-studio/discussion/menu-plan.json':'.local/menu-studio/menu-plan.json'});
    }
    if(arg)fs.writeFileSync(arg,JSON.stringify(plan,null,2),{flag:'wx'});
    else print(plan);
    return;
  }
  let next=graph,view={};
  if(cmd==='apply'){
    const input=read(arg);
    assert(input.version===version,'草稿已更新。请重新读取并合并，再提交当前 version。');
    assert(input.revision===undefined||input.revision===revision,'基线不一致');
    next=input.graph?Model.normalize(input.graph):patch(graph,input.edits);
    view=input.view||{};
  } else if(cmd==='focus') {
    view={page:arg,mode:mode||'flow',selected:selected||''};
  } else if(cmd==='restore') {
    assert(/^[\w-]+$/.test(arg),'版本号无效');
    const old=await api('/history/'+arg);
    assert(old.revision===revision,'历史版本基线不一致');
    next=Model.normalize(old.graph);
    view=old.view;
  } else throw Error('无法识别操作。请查看 --help');
  if(view.page)view={page:resolvePage(next,view.page).id,mode:view.mode||'flow',selected:view.selected||''};
  const found=Model.issues(next,base);
  if(cmd==='apply'&&found.some(i=>!i.warning))throw Error('未写入，结构检查失败 '+JSON.stringify(found));
  const updated=await api('/draft',{version,revision,graph:next,view,by:'agent'});
  print({...updated,view,issues:found,edited:Model.changes(graph,next).length});
}
module.exports={main,patch,inspect};
if(require.main===module)main(process.argv.slice(2)).catch(e=>{
  console.error(e.cause?.code==='ECONNREFUSED'?'请先启动本地工作台 start.py --no-browser，并选择相同的 --discussion 模式':e.message);
  process.exitCode=1;
});
