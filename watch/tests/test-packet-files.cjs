// Physical log reproduction. Native mock denies starting a second file call
// from inside any native file callback; uses virtual independent timer turns.
const fs=require('fs'),path=require('path'),assert=require('assert');
const root=path.resolve(__dirname,'../entry/src/main/js/default');
const rows=fs.readFileSync(path.join(__dirname,'exact-9947-39.jsonl'),'utf8').trim().split('\n').map(JSON.parse);
const meta=rows[0],packets=rows.slice(1,-1),body=packets.map(m=>m.s).join('');
const files={},kv={},msgs=[],tasks=new Map(),mods={};let now=0,seq=0,inNative=false,ops=0,writes=0,reads=0,mode='',skip20=false,reenterEnd=false;
const oldNow=Date.now;Date.now=()=>now;
function timer(fn,ms){const id=++seq;if(skip20&&ms===20){skip20=false;return id;}tasks.set(id,{fn,at:now+ms});return id;}
function advance(ms){let end=now+ms;for(;;){let first;for(const x of tasks)if(x[1].at<=end&&(!first||x[1].at<first[1].at))first=x;if(!first)break;tasks.delete(first[0]);now=first[1].at;first[1].fn();}now=end;}
function until(pred,ms=20000){let end=now+ms;while(!pred()&&now<end){let next=Infinity;for(const t of tasks.values())next=Math.min(next,t.at);if(next===Infinity||next>end){now=end;break;}advance(Math.max(0,next-now));}assert(pred(),JSON.stringify(msgs.at(-1)));}
function native(fn){assert(!inNative,'native callback reentry denied');ops++;timer(()=>{inNative=true;try{fn();}finally{inNative=false;}},40);}
const cat=u=>u.includes('qr_catalog');
mods['@system.file']={
 readText(o){reads++;native(()=>{if(mode==='prepare_read_lost'&&cat(o.uri))return;if(mode==='read_lost'&&!cat(o.uri)){mode='';return;}if(!(o.uri in files))o.fail('',301);else o.success({text:files[o.uri]});});},
 writeText(o){writes++;native(()=>{if(mode==='cover_not_written'&&o.uri.endsWith('.txt')){mode='';return;}if(mode==='catalog_not_written'&&cat(o.uri)){mode='';return;}files[o.uri]=(o.append?files[o.uri]||'':'')+o.text;if(mode==='catalog_callback_lost'&&cat(o.uri)){mode='';return;}o.success();});},
 delete(o){delete files[o.uri];if(o.success)o.success();}
};
mods['@system.storage']={get(o){o.success(kv[o.key]||o.default||'');},set(o){kv[o.key]=o.value;if(o.success)o.success();}};
function load(f){if(mods[f])return mods[f];const dep={};const s=fs.readFileSync(path.join(root,f),'utf8').replace(/^import (\w+) from '([^']+)';/gm,(_,n,k)=>{dep[n]=load(k.startsWith('@')?k:path.posix.join(path.posix.dirname(f),k));return 'var '+n+'=dep.'+n+';';});return mods[f]=Function('dep','setTimeout','clearTimeout',s.replace('export default ','return '))(dep,timer,i=>tasks.delete(i));}
const S=load('common/ReaderStore.js');
const legacy='x'.repeat(361)+'"<>;6;,';
assert.equal(S.hash(legacy),668143000);assert.equal(S.bytes(legacy),368);
const book=meta.book,old=[];
for(let i=0;i<3;i++){let uri='internal://app/qr_legacy_'+i;files[uri]=legacy;old.push({id:90000+i,book,ch:i,title:'Old',ct:'Old'+i,uri,h:668143000,bytes:368,chars:368});}
files['internal://app/qr_catalog_v1']=old.map(JSON.stringify).join('\n')+'\n';
const last=()=>msgs.at(-1);
let P=load('common/ReaderProtocol.js').create(m=>{msgs.push(m);if(reenterEnd&&m.t==='r_ack'){reenterEnd=false;P.receive({t:'r_end',id:m.id});}},()=>{},()=>{});
function receive(m){P.receive({...m});}
function expect(t,ms){until(()=>last()&&last().t===t,ms);}
receive({t:'r_status_req',id:1});expect('r_status');assert.equal(last().build,'1.0.44-packetfiles');assert.equal(last().usedBytes,1104);
const before=reads;for(let i=0;i<3;i++){receive({t:'r_have_req',id:10+i,book,ch:i,h:668143000,bytes:368,ct:'Old'+i});expect('r_have');assert(last().committed);}assert.equal(reads,before);
receive({t:'r_have_req',id:13,book,ch:3,h:meta.h,bytes:meta.bytes,ct:meta.ct});expect('r_have');assert(!last().committed);
const short='第二章测试1234567890',small={...meta,id:100002,ch:4,ct:'Chapter4',parts:1,chars:short.length,bytes:S.bytes(short),h:S.hash(short),count:short.length};
receive({t:'r_batch',id:meta.batch,book,chs:[3,4],title:'Synthetic',bytes:meta.bytes+small.bytes,art:100,hash:1});expect('r_batch_ready');assert.equal(last().needArt,false);
receive(meta);expect('r_ready');
let n=0;
for(const p of packets){
 const prior=writes;receive(p);until(()=>last().t==='r_ack'&&last().i===p.i);assert.equal(writes,prior+1);n++;
}
assert.equal(n,39);assert.equal(Object.keys(files).filter(k=>k.includes('_100001_')).length,39);
assert(!files['internal://app/qr_catalog_v1'].includes('143832721'),'no publish before r_end');
const beforeRetry=writes;receive(packets.at(-1));expect('r_ack');assert.equal(writes,beforeRetry);
mode='catalog_callback_lost';receive({t:'r_end',id:meta.id});expect('r_done');
assert(last().h===143832721);
const stages=msgs.filter(m=>m.id===meta.id&&m.t==='r_saving').map(m=>m.stage);
assert.deepEqual(stages,['commit_enter','catalog_write','catalog_verify_schedule','catalog_verify']);
const beforeEnd=ops;receive({t:'r_end',id:meta.id});expect('r_done');assert.equal(ops,beforeEnd);
receive(small);expect('r_ready');reenterEnd=true;receive({t:'r_data',id:small.id,i:0,s:short,h:small.h});expect('r_done');assert(last().ch===4);
receive({t:'r_finish',id:100019,batch:meta.batch,count:2,bytes:meta.bytes+small.bytes});expect('r_finished');
assert.equal(last().count,2);
let entries;S.list(x=>entries=x);until(()=>entries!==undefined);
const row=entries.find(x=>x.ch===3);assert(row&&row.n===39);
let result;S.chapterRead(row,s=>result=s,e=>assert.fail(JSON.stringify(e)));until(()=>result!==undefined);assert.equal(result,body);assert.equal(S.bytes(result),9947);assert.equal(result.length,3450);assert.equal(S.hash(result),143832721);
for(const x of old)assert.equal(files[x.uri],legacy);
console.log('PASS exact user 39 packets/last248B hash2884055039; native reentry denied; legacy3+new3+new4, lost append callback, reentrant end, duplicate end zero IO, exact full readback');
// Deferred read timer lost once. Exact duplicate data resumes pending read,
// no duplicate write or false ACK.
const lost={...small,id:100003,ch:5,parts:1};delete lost.batch;
receive(lost);expect('r_ready');skip20=true;let w=writes;receive({t:'r_data',id:lost.id,i:0,s:short,h:lost.h});advance(100);assert(last().t!=='r_ack');receive({t:'r_data',id:lost.id,i:0,s:short,h:lost.h});expect('r_ack');assert.equal(writes,w+1);
mode='catalog_not_written';receive({t:'r_end',id:lost.id});expect('r_error');assert(last().reason.startsWith('storage:catalog_'));assert(!files['internal://app/qr_catalog_v1'].includes('"ch":5'));
for(const x of old)assert.equal(files[x.uri],legacy);
console.log('PASS lost scheduled read resumed by exact retry; catalog append not persisted yields specific error without old-data loss');
// Prior 512B and 1–2KiB multi-file formats use exactly the old URI/n schema.
// New reader verifies them without any conversion or overwrite.
for(const parts of [['甲'.repeat(170),'乙'.repeat(100)],['甲'.repeat(682),'乙'.repeat(333)+'😀']]){
 const uri='internal://app/qr_previous_'+parts[0].length,t=parts.join('');
 for(let i=0;i<parts.length;i++)files[uri+'_p'+i]=parts[i];
 let got;S.chapterRead({uri,n:parts.length,bytes:S.bytes(t),chars:t.length,h:S.hash(t)},v=>got=v,e=>assert.fail(JSON.stringify(e)));until(()=>got!==undefined);assert.equal(got,t);
}
console.log('PASS old 512B and 1–2KiB multipart compatibility');
// Reproduce the fourth-chapter failure with a catalog callback that never fires.
// This batch also rolls over the index page and replaces an existing chapter.
const chapterNumbers=Array.from({length:11},(_,i)=>309+i);
const batchId=200000;
const previousUri='internal://app/qr_previous_312';
files[previousUri]='要替换的正文';
files['internal://app/qr_catalog_v1']+='\n'+JSON.stringify({
 id:155000,book,ch:312,title:'Synthetic',ct:'Original',uri:previousUri,
 h:S.hash(files[previousUri]),bytes:S.bytes(files[previousUri]),chars:files[previousUri].length
})+'\n';
receive({t:'r_batch',id:batchId,book,chs:chapterNumbers,title:'Synthetic',
 bytes:S.bytes(short)*chapterNumbers.length,art:0,hash:0});
expect('r_batch_ready');
for(const [offset,ch] of chapterNumbers.entries()){
 const id=batchId+1+offset;
 if(offset===3)mode='prepare_read_lost';
 const prepReads=reads;
 receive({...small,id,ch,batch:batchId,ct:'Chapter '+ch});
 expect('r_ready');
 if(offset>=3)assert.equal(reads,prepReads,'each additional chapter uses verified catalog cursor');
 mode='';
 receive({t:'r_data',id,i:0,s:short,h:S.hash(short)});expect('r_ack');
 receive({t:'r_end',id});expect('r_done');assert.equal(last().ch,ch);
}
receive({t:'r_finish',id:batchId+30,batch:batchId,count:11,bytes:11*S.bytes(short)});
expect('r_finished');
assert(Object.keys(files).some(u=>u.includes('qr_catalog_v2_')));
assert(!(previousUri in files));
let completedCatalog;
S.list((list,found,uri,error)=>{assert(!error);completedCatalog=list;});
until(()=>completedCatalog!==undefined);
for(const ch of chapterNumbers){
 const row=completedCatalog.find(x=>x.book===book&&x.ch===ch);
 assert(row&&row.h===S.hash(short)&&files[row.uri]===short);
}
for(const x of old)assert.equal(files[x.uri],legacy);
console.log('PASS 11 chapters, missing fourth prepare callback, index rollover and replacement');
const cover='12f'.repeat(432),coverHash=S.hash(cover);
function transferCover(id,modeToSet){
 receive({t:'r_batch',id,book,title:'Synthetic',chs:[],bytes:0,art:cover.length,hash:coverHash,artFormat:'rgb444'});
 expect('r_batch_ready');assert(last().needArt);
 for(let offset=0;offset<cover.length;offset+=512){
  if(offset+512>=cover.length)mode=modeToSet;
  const fragment={t:'r_art',id:id+1+offset,batch:id,off:offset,data:cover.slice(offset,offset+512)};
  receive(fragment);until(()=>last().t==='r_art_ack'&&last().id===fragment.id);
  if(offset+512>=cover.length){
   assert.equal(last().saved,!modeToSet);
   const previous=writes;receive(fragment);assert.equal(writes,previous);
  }
 }
 receive({t:'r_finish',id:id+2000,batch:id,count:0,bytes:0});expect('r_finished');
}
transferCover(300000,'cover_not_written');assert(!kv['qr_art_'+book]);
transferCover(304000,'');assert.equal(kv['qr_art_'+book],'r'+coverHash);
let savedCover;
S.cover(book,(_,pixels)=>{savedCover=pixels;});
until(()=>savedCover!==undefined);
assert.equal(savedCover,cover);
console.log('PASS cover-only batch, failed cover retains default, retry, readback and finish');
Date.now=oldNow;
