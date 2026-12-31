// Line-delimited peer for the JVM integration test. Only the platform I/O is mocked.
const fs=require('fs'),path=require('path'),readline=require('readline'),assert=require('assert');
const root=path.resolve(__dirname,'../entry/src/main/js/default');
let dropTimers=false, bodyWrites=0, catalogWrites=0;
let fresh=false;
let files={},kv={},fail=false,timers={},timer=0,tx=[],listener;
const modules={
 '@system.file':{
  readText(o){if(!(o.uri in files))o.fail('',301);else if(Buffer.byteLength(files[o.uri])>4096)o.fail('',302);else o.success({text:files[o.uri]});},
  readArrayBuffer(o){if(!(o.uri in files))o.fail('',301);else o.success({buffer:Buffer.from(files[o.uri]).subarray(o.position||0,(o.position||0)+(o.length||4096))});},
  delete(o){delete files[o.uri];if(o.success)o.success();},
  writeText(o){
    if(o.uri.includes('qr_catalog'))catalogWrites++;else bodyWrites++;
    if(fail)return o.fail();files[o.uri]=(o.append?files[o.uri]||'':'')+o.text;o.success();},
  writeArrayBuffer(o){files[o.uri]=Buffer.from(o.buffer);o.success();},
  get(o){if(o.uri in files)o.success({length:files[o.uri].length});else o.fail();}
 },
 '@system.storage':{
  get(o){if(fresh&&!(o.key in kv)&&!o.key.startsWith('qr_art_'))return;o.success(kv[o.key]||o.default||'');},
  set(o){if(fresh&&o.key==='qr_marks_v1')throw Error('empty sync must skip write');kv[o.key]=o.value;o.success();}
 },
 '@system.router':{replace(){}},'@system.brightness':{setKeepScreenOn(){}}
};
function load(f){
 if(modules[f])return modules[f];
 const deps={};
 const code=fs.readFileSync(path.join(root,f),'utf8').replace(/^import (\w+) from '([^']+)';/gm,(_,n,k)=>{
   deps[n]=load(k.startsWith('@')?k:path.posix.join(path.posix.dirname(f),k));
   return 'var '+n+'=deps.'+n+';';
 });
 return modules[f]=Function('deps','setTimeout','clearTimeout',code.replace('export default ','return '))(
   deps,(fn,ms)=>{if(dropTimers&&(ms===20||ms===50))return ++timer;timers[++timer]={fn,ms};return timer},id=>delete timers[id]);
}
global.FeatureAbility={
 subscribeMsg(o){listener=o.success;},
 sendMsg(o){tx.push(JSON.parse(o.message));o.success();}
};
const S=load('common/ReaderStore.js');
const options=load('pages/link/index.js');
const vm=Object.assign({},options,options.data);
function tick(ms){for(const id of Object.keys(timers)){const t=timers[id];if(t&&t.ms===ms){delete timers[id];t.fn();}}}
function setup(m){
 files={};kv={};timers={};fail=false;tx=[];fresh=m.fresh===true;
 const records=[];
 for(let i=0;i<m.stored;i++){
  if(m.hole===i)continue;
  const s='内容'+i+'😀',uri='internal://app/qr_'+i;
  files[uri]=s;
  records.push(JSON.stringify({book:m.book,title:'整本书名',ch:i,ct:'章节'+i,uri,h:S.hash(s),bytes:S.bytes(s),chars:s.length}));
 }
 if(!fresh){
 files['internal://app/qr_catalog_v1']=records.join('\n')+'\n';
 kv.qr_progress_v1=JSON.stringify({book:m.book,ch:m.point,p:2,v:3});
 kv.qr_marks_v1=JSON.stringify([{book:m.book,ch:6,p:4,v:3}]);
 }
 fail=m.fail;
 vm.onInit();tick(500);tick(100);tick(100);
 listener({message:JSON.stringify({t:'ping',id:123})});
 assert(vm.online&&tx.pop().t==='pong');
}
readline.createInterface({input:process.stdin}).on('line',line=>{
 const m=JSON.parse(line);
 let result;
 if(m.t==='setup'){setup(m);result={ready:true};}
 else if(m.t==='inspect'){
  let list;S.list(items=>list=items);for(let n=0;n<1000&&!list;n++){tick(20);tick(50);}
  tick(38000);
  result={bodyWrites,catalogWrites,total:list.length,completed:vm.completed,result:vm.resultTitle,offline:!vm.online,
    marks:JSON.parse(kv.qr_marks_v1||'[]').length,art:!!kv['qr_art_'+m.book],count:list[list.length-1].count};
 }else{
  // Simulate missing deferred reads, catalog start and catalog verification.
  dropTimers=m.dropTimers===true;
  delete m.dropTimers;
  tx=[];listener({message:JSON.stringify(m)});for(let queued=0;queued<1000&&Object.values(timers).some(t=>t.ms===20||t.ms===50);queued++){tick(20);tick(50);}
  if(fresh){tick(1000);tick(1000);}
  if(m.t==='r_data'&&!fail){
    assert(vm.transmitting);assert.equal(vm.titleLine,'整本书名');assert(vm.batchPercent<100);
  }
  result=tx.find(m=>m.t!=='r_saving')||tx[tx.length-1]||{};
 }
 process.stdout.write(JSON.stringify(result)+'\n');
});
