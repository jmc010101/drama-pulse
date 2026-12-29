// Run: node --test doc/tests/withdraw-config-editor.test.cjs
// These tests exercise configuration semantics and import/export state, not browser layout.
const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const vm=require('node:vm');
const html=fs.readFileSync(path.join(__dirname,'../withdraw-config-editor.html'),'utf8');
const reference=JSON.parse(html.match(/<script id="reference-config" type="application\/json">([\s\S]*?)<\/script>/)[1]);
const script=html.match(/<script>([\s\S]*?)<\/script>/)[1];
function app(options={}){
  const elements=new Map();
  function element(id){if(!elements.has(id))elements.set(id,{value:'',textContent:'',innerHTML:'',hidden:false,disabled:false,listeners:{},style:{},focus(){},select(){},addEventListener(k,fn){this.listeners[k]=fn},showModal(){this.open=true},close(){this.open=false}});return elements.get(id)}
  element('#reference-config').textContent=JSON.stringify(reference);
  const store=options.store||new Map();
  const localStorage={getItem:k=>store.get(k)??null,setItem(k,v){if(options.storageFails)throw new Error('Storage blocked');store.set(k,v)}};
  const navigator={clipboard:{async writeText(value){if(options.clipboardFails)throw new Error('Clipboard blocked');options.copied?.(value)}}};
  const context=vm.createContext({document:{querySelector:element,execCommand:()=>false},localStorage,navigator,window:{addEventListener(){}},setTimeout(){},clearTimeout(){},confirm:()=>true,console});
  vm.runInContext(script,context);
  return {element,run(code){return vm.runInContext(code,context)},state(){return JSON.parse(element('#json-output').value)}};
}
function copy(v){return JSON.parse(JSON.stringify(v))}
test('reference matches source configuration without the three comment fields',()=>{
  const a=app();
  const source=JSON.parse(fs.readFileSync(path.join(__dirname,'../../app/src/main/assets/reward/withdraw_config.json'),'utf8'));
  for(const key of ['_comment','_watchByPayoutNumber_comment','_watchActivationPolicy_comment'])delete source[key];
  assert.deepEqual(reference,source);
  assert.deepEqual(a.state(),reference);
  assert.equal(a.run('validate(config).errors.length'),0);
});
test('missing payout, empty payout, API limit boundary and zero limit have distinct behavior',()=>{
  const a=app();
  const input={market:'br',revenue:0.1,age:1,count:4};
  const route=(t,s=input)=>a.run(`simulate(${JSON.stringify(t)},${JSON.stringify(s)})[0]`);
  const tier=copy(reference.tiers[0]);
  assert.equal(route(tier),'走 API 出款');
  assert.equal(route(tier,{...input,count:5}),'本地提现');
  assert.equal(route(tier,{...input,age:50,count:5}),'本地提现');
  assert.equal(route(tier,{...input,revenue:0.099999}),'本地提现');
  tier.payout={dailyApiLimitsByAge:[{day:1,maxCount:0}]};
  assert.equal(route(tier,{...input,count:0}),'本地提现');
  tier.payout={};assert.equal(route(tier,{...input,count:100}),'走 API 出款');
  delete tier.payout;assert.equal(route(tier,{...input,revenue:100}),'本地提现');
});
test('US uses regional USD base including client bundled fallback; other markets do not expose API tiers',()=>{
  const a=app(),tier=copy(reference.tiers[0]);
  delete tier.baseAmountOverrideByRegion;
  assert.equal(a.run(`simulate(${JSON.stringify(tier)},{market:'us',revenue:0.1,age:1,count:0})[0]`),'本地提现');
  assert.equal(a.run(`simulate(${JSON.stringify(tier)},{market:'us',revenue:1,age:1,count:0})[0]`),'走 API 出款');
  assert.equal(a.run(`simulate(${JSON.stringify(tier)},{market:'other',revenue:100,age:1,count:0})[0]`),'不展示该特殊档');
});
test('malformed limits cannot silently export as unlimited',()=>{
  const a=app();
  for(const rules of [[{day:2,maxCount:5}],[{day:1,maxCount:-1}],[{day:1,maxCount:1.5}],[{day:1,maxCount:2},{day:1,maxCount:5}],null,'oops']){
    const c=copy(reference);c.tiers[0].payout.dailyApiLimitsByAge=rules;
    assert.ok(a.run(`validate(${JSON.stringify(c)}).errors.length`)>0);
  }
});
test('invalid imports leave current configuration untouched; unknown fields survive editing',()=>{
  const a=app(),initial=a.state();
  for(const bad of ['{','null','{"tiers":[null]}','{"tiers":[{"id":"tier_01","amount":{"us":0.1},"payout":null}]}']){
    a.element('#import-json').value=bad;a.element('#import-apply').onclick();
    assert.equal(a.element('#import-error').hidden,false);assert.deepEqual(a.state(),initial);
  }
  const imported=copy(reference);imported.custom={memo:'运营注释'};imported.tiers[0].extra={future:[1,2]};
  delete imported.tiers[0].payout;
  a.element('#import-json').value=JSON.stringify(imported);a.element('#import-apply').onclick();
  assert.deepEqual(a.state(),imported);
  a.element('#editor').listeners.change({target:{id:'payout-mode',value:'unlimited',dataset:{}}});
  assert.deepEqual(a.state().tiers[0].payout,{});
  assert.deepEqual(a.state().custom,imported.custom);
  assert.deepEqual(a.state().tiers[0].extra,imported.tiers[0].extra);
  a.element('#editor').listeners.change({target:{id:'payout-mode',value:'local',dataset:{}}});
  assert.equal(Object.hasOwn(a.state().tiers[0],'payout'),false);
});
test('numeric edits update exported JSON immediately; invalid values block downloads',()=>{
  const a=app();
  a.element('#editor').listeners.input({target:{type:'number',value:'8',dataset:{path:encodeURIComponent(JSON.stringify(['threshold','watch']))}}});
  assert.equal(a.state().tiers[0].threshold.watch,8);
  a.element('#editor').listeners.input({target:{type:'number',value:'',dataset:{path:encodeURIComponent(JSON.stringify(['payout','dailyApiLimitsByAge',0,'maxCount']))}}});
  assert.equal(a.element('#download').disabled,true);
  assert.equal(a.element('#copy').disabled,true);
});
test('activation gate defaults remain intact when changing only reset behavior',()=>{
  const a=app();a.run('selected=3; delete config.tiers[3].threshold.watchActivationPolicy.postWatchGate; render()');
  a.element('#editor').listeners.change({target:{type:'checkbox',checked:false,dataset:{path:encodeURIComponent(JSON.stringify(['threshold','watchActivationPolicy','postWatchGate','resetWatchProgressOnCheckIn']))}}});
  assert.deepEqual(a.state().tiers[3].threshold.watchActivationPolicy.postWatchGate,{type:'next_day_check_in_loop',resetWatchProgressOnCheckIn:false});
  assert.equal(a.run('validate(config).errors.length'),0);
});
test('duplicate IDs and broken lottery references are rejected',()=>{
  const a=app(),c=copy(reference);c.tiers[1].id=c.tiers[0].id;
  assert.ok(a.run(`validate(${JSON.stringify(c)}).errors.length`)>0);
  c.tiers[1].id='tier_02';c.tiers[1].lottery.hidesTiers=['unknown'];
  assert.ok(a.run(`validate(${JSON.stringify(c)}).errors.length`)>0);
});

test('copy persists the exact JSON and restores it on the next page load',async()=>{
  const store=new Map();let clipboard;
  const a=app({store,copied:v=>clipboard=v});
  a.run('config.tiers[0].threshold.watch=9;config.operatorMemo="保留额外字段";dirty=true;refresh()');
  await a.element('#copy').onclick();
  assert.deepEqual(JSON.parse(clipboard),a.state());
  assert.match(a.element('#toast').textContent,/已复制，并已持久化/);
  assert.equal(a.run('dirty'),false);
  const b=app({store});
  assert.deepEqual(b.state(),a.state());
  assert.match(b.element('#source-label').textContent,/本机保存的草稿/);
  assert.match(b.element('#save-status').textContent,/已持久化/);
  assert.equal(Object.hasOwn(b.state(),'referenceVersion'),false);
  b.run('config.tiers[0].threshold.watch=10;dirty=true;refresh()');
  assert.match(b.element('#save-status').textContent,/尚未持久化/);
  assert.equal(app({store}).state().tiers[0].threshold.watch,9);
});
test('clipboard or storage failure does not overwrite the last saved draft',async()=>{
  const store=new Map(),a=app({store});await a.element('#copy').onclick();
  const snapshot=JSON.stringify([...store]);
  for(const failure of [{clipboardFails:true},{storageFails:true}]){
    const b=app({store,...failure});b.run('config.tiers[0].threshold.watch=11;dirty=true;refresh()');
    await b.element('#copy').onclick();
    assert.equal(JSON.stringify([...store]),snapshot);
    assert.equal(b.run('dirty'),true);
    assert.match(b.element('#toast').textContent,failure.clipboardFails?/未能自动复制或保存/:/已复制，但本机保存失败/);
  }
});
test('invalid and incompatible drafts fall back without deleting the stored backup',()=>{
  for(const raw of ['broken JSON',JSON.stringify({schemaVersion:1,referenceVersion:'1.0.5',savedAt:new Date().toISOString(),config:reference}),JSON.stringify({schemaVersion:1,referenceVersion:'1.0.6',savedAt:new Date().toISOString(),config:{tiers:null}})]){
    const store=new Map([['cashdrama.withdraw-config-editor.draft.v1',raw]]),a=app({store});
    assert.deepEqual(a.state(),reference);
    assert.match(a.element('#save-status').textContent,/无法读取或与参考版本不兼容/);
    assert.equal(store.size,1);
  }
});
test('editing during asynchronous copy persists only the copied snapshot',async()=>{
  const store=new Map(),a=app({store,copied:()=>a.run('config.tiers[0].threshold.watch=12;dirty=true')});
  await a.element('#copy').onclick();
  assert.equal(a.state().tiers[0].threshold.watch,8);
  assert.equal(a.run('config.tiers[0].threshold.watch'),12);
  assert.equal(a.run('dirty'),true);
  assert.equal(app({store}).state().tiers[0].threshold.watch,8);
  assert.match(a.element('#toast').textContent,/新修改尚未保存/);
});
test('JSON links disambiguate repeated keys across tiers, regions, and array rows',()=>{
  const a=app();
  for(const path of [ ['tiers',0,'amount','us'], ['tiers',1,'amount','us'], ['tiers',0,'threshold','watch'], ['tiers',0,'thresholdByRegion','us','watch'], ['tiers',0,'payout','dailyApiLimitsByAge',1,'maxCount'] ]){
    const actual=a.run(`(()=>{const text=JSON.stringify(config,null,2),entries=indexJsonText(text),entry=entries.find(e=>JSON.stringify(e.path)===${JSON.stringify(JSON.stringify(path))});return JSON.stringify({path:entryAtOffset(entries,entry.valueStart).path,value:JSON.parse(text.slice(entry.valueStart,entry.end))})})()`);
    const expected=path.reduce((value,key)=>value[key],reference);
    assert.deepEqual(JSON.parse(actual),{path,value:expected});
  }
});
test('JSON source indexing and syntax rendering handle escaped strings and HTML safely',()=>{
  const a=app(),sample={memo:'value with "quote", slash \\ and </span><script>alert(1)</script>',tiers:[{id:'tier_01',amount:{us:0.1},payout:{}}]};
  const result=JSON.parse(a.run(`(()=>{const text=JSON.stringify(${JSON.stringify(sample)},null,2),entries=indexJsonText(text),e=entries.find(e=>e.path[0]==='memo');return JSON.stringify({value:JSON.parse(text.slice(e.valueStart,e.end)),html:colorJson(text.split('\\n')[1])})})()`));
  assert.equal(result.value,sample.memo);
  assert.ok(!result.html.includes('<script>'));
  assert.ok(result.html.includes('&lt;script&gt;'));
});
