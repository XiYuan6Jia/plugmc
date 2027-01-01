// node --test scripts/menu-studio/test.cjs
const {test}=require('node:test');
const assert=require('node:assert/strict');
const {readFileSync}=require('node:fs');
const {join}=require('node:path');
const {runInNewContext}=require('node:vm');
const source=['catalog.js','model.js'].map(f=>readFileSync(join(__dirname,f),'utf8')).join('\n');
const {Model,CATALOG}=runInNewContext(source+'\n;({Model,CATALOG})');
const base=Model.normalize(CATALOG);
const edit=()=>Model.copy(base);
const link=(g,id)=>g.links.find(e=>e.id===id);
const page=(g,id)=>g.pages.find(p=>p.id===id);
const has=(g,str)=>Model.issues(g,base).some(i=>i.reason.includes(str));

test('catalog contains a usable v18 hierarchy and stable JSON round trip',()=>{
  assert.equal(Model.issues(base,base).length,0);
  assert.equal(Model.paths(base).size,base.pages.length-1);
  assert.equal(Model.paths(base).has('bazaar'),false);
  assert.equal(link(base,'main-11').target,'economy');
  assert.equal(link(base,'economy-19').cmd,'/shop');
  assert.equal(Model.changes(base,Model.normalize(JSON.parse(JSON.stringify(base)))).length,0);
});
test('moving an entrance keeps the shared page and flags the old return route',()=>{
  const g=edit();
  link(g,'economy-20').parent='world';
  assert.equal(link(g,'main-19').target,'afu');
  assert.equal(Model.changes(base,g).length,1);
  assert.ok(has(g,'仍返回原页面'));
  page(g,'afu').back='*';
  assert.ok(!has(g,'仍返回原页面'));
  assert.equal(page(base,'afu').back,'economy');
});
test('reserved, occupied and out-of-range slots',()=>{
  const g=edit(), e=link(g,'economy-19');
  e.slot=45;assert.ok(has(g,'冲突'));
  e.slot=4;assert.ok(has(g,'动态布局'));
  e.slot=20;assert.ok(has(g,'冲突'));
  page(g,'economy').rows=2;assert.ok(has(g,'超出'));
  e.slot=null;
  assert.equal(Model.normalize(g).links.find(x=>x.id===e.id).slot,null);
});
test('missing and cyclic back targets, disconnected subtree, invalid imports',()=>{
  const g=edit();
  page(g,'shop').back='item'; page(g,'goods').back='shop';
  assert.ok(has(g,'循环'));
  page(g,'shop').back='';assert.ok(has(g,'没有返回'));
  g.links=g.links.filter(e=>e.target!=='shop');
  assert.ok(has(g,'无法到达'));
  link(g,'main-11').target='missing';assert.throws(()=>Model.normalize(g));
  const duplicate=edit();duplicate.links.push(duplicate.links[0]);
  assert.throws(()=>Model.normalize(duplicate));
});
test('command index includes aliases, subcommands and service-based page links',()=>{
  const g=edit();
  link(g,'economy-19').cmd='/store';
  const refs=cmd=>Model.references(g,CATALOG.commands.find(c=>c.cmd===cmd));
  assert.ok(refs('/shop').some(x=>x.id==='economy-19'));
  assert.ok(refs('/menu').some(x=>x.id==='main-11'));
  assert.ok(refs('/stock').some(x=>x.id==='economy-23'));
});

const {patch,inspect}=require('./control.cjs');
test('background edits are atomic and grid preview matches the selected page',()=>{
  const next=patch(base,[
    {type:'pages',id:'mine',set:{title:'我的',back:'main'}},
    {type:'links',id:'to-mine',set:{parent:'main',label:'我的',target:'mine',slot:43}},
    {type:'links',id:'mailbox',set:{parent:'mine',label:'邮箱',target:'mail',slot:13}},
    {type:'pages',id:'mail',set:{back:'*'}}
  ]);
  assert.equal(inspect(next,'我的').grid[1][4],'邮箱');
  assert.equal(inspect(next,'mine').grid[5][0],'返回');
  assert.equal(inspect(next,'main').grid[4][7],'我的');
  assert.equal(Model.issues(next,base).length,0);
  assert.throws(()=>patch(next,[{type:'pages',id:'mine',remove:true}]));
  assert.equal(next.pages.length,base.pages.length+1);
  assert.ok(!base.pages.some(x=>x.id==='mine'));
});
