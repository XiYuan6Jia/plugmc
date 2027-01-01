// The localhost editor shares drafts with control.cjs. file:// stays fully offline.
const StudioSync = (() => {
  const online = location.protocol === 'http:' && location.hostname === '127.0.0.1'
    && ['18736','18737'].includes(location.port);
  const pendingKey = storage+'-pending';
  const button = document.querySelector('#sync');
  const headers = {'X-Menu-Studio':'1','Content-Type':'application/json'};
  let version = null, pending = false, busy = false, timer, conflict, lastReport = '', lastPing = 0;
  const view = () => ({page:current, selected, mode:flow?'flow':'grid'});
  function status(text, warn=false) {
    button.textContent=text;
    button.classList.toggle('warn',warn);
  }
  function cache(dirty) {
    try {
      if (dirty) localStorage.setItem(pendingKey,JSON.stringify({version,graph}));
      localStorage.setItem(storage,JSON.stringify(graph));
      if (!dirty) localStorage.removeItem(pendingKey);
    } catch { saved=false; }
  }
  function edited() {
    if (!online) return;
    pending=true;
    cache(true);
    if (conflict) return;
    status('正在同步');
    clearTimeout(timer);
    timer=setTimeout(tick,350);
  }
  function apply(doc, initial) {
    const incoming=Model.normalize(doc.graph);
    if (!initial) {
      undo.push(snapshot());
      if (undo.length>80) undo.shift();
      redo=[];
    }
    graph=incoming;
    const target=doc.view.page || current;
    if (doc.view.mode) flow=doc.view.mode==='flow';
    if (doc.by==='agent' && doc.view.page) {
      $('#search').value='';
      treeMode=true;
    }
    visit(page(target)?target:'main',doc.view.selected||'');
    version=doc.version;
    cache(false);
    render();
    $('#canvas').scrollTop=0;
    if (selected) $('#stage .selected')?.scrollIntoView({block:'nearest'});
    if (!initial) toast('已同步工作区方案');
  }
  async function load() {
    const h={...headers};
    if (version) h['If-None-Match']=version;
    const r=await fetch('/draft',{headers:h,cache:'no-store'});
    if (r.status===304) return null;
    if (!r.ok) throw Error();
    return r.json();
  }
  async function push() {
    const body=JSON.stringify({revision,version,graph,view:view(),by:'browser'});
    pending=false;
    try {
      const r=await fetch('/draft',{method:'POST',headers,body,keepalive:body.length<16000});
      if (r.status===409) {
        pending=true;
        conflict=await load();
        return;
      }
      if (!r.ok) throw Error();
      version=(await r.json()).version;
      cache(pending);
    } catch (e) {
      pending=true;
      throw e;
    }
  }
  async function report() {
    const stage=$('#stage');
    const state=JSON.stringify({...view(),version,trail,title:page(current).title,
      visible:document.visibilityState,dirty:pending,conflict:!!conflict,
      count:stage.querySelectorAll('[data-edge]').length,
      width:document.documentElement.clientWidth,height:document.documentElement.clientHeight,
      overflow:$('#canvas').scrollWidth>$('#canvas').clientWidth+2,
      issues:issues.length,changes:changes.length});
    if (state===lastReport && Date.now()-lastPing<5000) return;
    await fetch('/status',{method:'POST',headers,body:state});
    lastReport=state; lastPing=Date.now();
  }
  function editing() {
    return dialog.open || drag || document.activeElement?.matches('#fields input,#fields textarea,#fields select');
  }
  async function tick() {
    if (!online || busy) return;
    busy=true;
    try {
      if (conflict) { await report(); return; }
      if (pending && version!==null) await push();
      else {
        const doc=await load();
        if (doc) {
          if (doc.revision!==revision) { status('基线已变，请导出',true); return; }
          if (pending && doc.version && doc.version!==version) conflict=doc;
          else if (!doc.version || pending) {
            version=doc.version;
            await push();
          } else if (!editing()) apply(doc,version===null);
          else { status('有更新，结束编辑后同步'); return; }
        }
      }
      status(conflict?'版本冲突 · 处理':pending?'正在同步':'工作区已同步',!!conflict);
      await report();
    } catch { status('同步中断 · 重试',true); }
    finally { busy=false; }
  }
  async function flush() {
    if (!online || conflict || version===null) throw Error('等待同步完成');
    for(let i=0;busy&&i<40;i++) await new Promise(resolve=>setTimeout(resolve,50));
    if (busy) throw Error('等待同步完成');
    if (pending) await tick();
    if (pending || conflict) throw Error('尚未同步');
    return version;
  }
  function start() {
    if (!online) return;
    button.hidden=false;
    status('连接工作区');
    try {
      const local=JSON.parse(localStorage.getItem(pendingKey));
      if (local) { graph=Model.normalize(local.graph);pending=true;version=local.version;render(); }
    } catch { status('本机缓存异常，请导出',true);return; }
    button.onclick=()=>{
      if (!conflict) { tick(); return; }
      modal('工作区出现更新','当前编辑和工作区的版本不同。可以先下载本机草稿。选择工作区版本后，仍可撤销。选择本机版本时，工作区上一版会自动归档。',
        btn('download','','下载本机草稿')+'<button id="keepLocal">保留本机</button><button class="primary" id="keepRemote">使用工作区</button>');
      $('#keepRemote').onclick=()=>{
        dialog.close();pending=false;apply(conflict,false);conflict=null;tick();
      };
      $('#keepLocal').onclick=()=>{
        dialog.close();version=conflict.version;conflict=null;edited();tick();
      };
    };
    window.addEventListener('beforeunload',e=>{
      if (pending||conflict) {e.preventDefault();e.returnValue='';}
    });
    window.addEventListener('focus',tick);
    tick();
    setInterval(tick,1200);
  }
  return {start,edited,flush,online};
})();
