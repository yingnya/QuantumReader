function commit(S,m,t,cb){let parts=[],v='',b=0;for(const c of t){const n=Buffer.byteLength(c);if(b+n>256){parts.push(v);v='';b=0;}v+=c;b+=n;}if(v)parts.push(v);const st=S.stage({...m,parts:parts.length});let i=0;function next(){if(i===parts.length){S.finishStage(st,cb);return;}S.push(st,parts[i++],(ok,e)=>{if(!ok){S.discard(st);cb(false,e);return;}next();});}S.prepareStage(st,(ok,e)=>{if(!ok){cb(false,e);return;}next();});drainFast();}
const fs=require('fs'),path=require('path'),assert=require('assert');
const root=path.resolve(__dirname,'../entry/src/main/js/default');
let files={},kv={},tm=0,timers={},fast={},writeFail=false,readFail=false,messages=[],states=[],progress=[];
const mods={'@system.file':{readText(o){if(readFail||!(o.uri in files))o.fail('missing',1);else o.success({text:files[o.uri]})},writeText(o){if(writeFail)o.fail('oops',1);else{files[o.uri]=(o.append?files[o.uri]||'':'')+o.text;o.success()}}},'@system.storage':{get(o){o.success(kv[o.key]||o.default)},set(o){kv[o.key]=o.value;if(o.success)o.success()}}};
function drainFast(){for(let n=0;n<512;n++){const id=Object.keys(fast)[0];if(!id)return;const fn=fast[id];delete fast[id];fn();}throw Error('fast loop');}
function load(f){if(mods[f])return mods[f];let m={};let src=fs.readFileSync(path.join(root,f),'utf8').replace(/^import (\w+) from '([^']+)';/gm,(_,n,k)=>{m[n]=load(k.startsWith('@')?k:path.posix.join(path.posix.dirname(f),k));return 'var '+n+'=m.'+n+';'});return mods[f]=Function('m','setTimeout','clearTimeout',src.replace('export default ','return '))(m,(fn,ms)=>{if(ms===60000)return ++tm;const id=++tm;if(ms<=50&&f.startsWith('common/'))fast[id]=fn;else timers[id]=fn;return id},id=>{delete timers[id];delete fast[id]})}
const W=load('common/ReaderSyncCore.js'),S=load('common/ReaderStore.js'),P=load('common/ReaderProtocol.js').create(m=>messages.push(m),(s,p)=>{states.push(s);progress.push(p)},()=>{});
const origReceive=P.receive;P.receive=m=>{origReceive(m);drainFast();};
const last=()=>messages[messages.length-1];
const book='Book1234',text='甲乙\n\n😀XYZ',chunks=['甲乙\n','\n😀XYZ'];
function start(id,s=text){P.receive({t:'r_start',id,book,title:'书名',ch:0,ct:'第一章',parts:2,chars:s.length,bytes:S.bytes(s),h:S.hash(s)})}
function chunk(id,i,s){P.receive({t:'r_data',id,i,s,h:S.hash(s)})}
start(1);assert.equal(last().t,'r_ready');chunk(1,0,chunks[0]);assert.equal(last().t,'r_ack');start(1);assert.equal(last().t,'r_ready');chunk(1,0,chunks[0]);chunk(1,1,chunks[1]);P.receive({t:'r_end',id:1});assert.equal(last().t,'r_done');P.receive({t:'r_end',id:1});assert.equal(last().t,'r_done');
assert(progress.includes(45)&&progress.includes(100));
let orig;S.list(x=>{assert.equal(x.length,1);orig=x[0];assert.equal(files[x[0].uri],text)});
start(2);chunk(2,1,chunks[1]);assert.equal(last().reason,'chunk');start(3);chunk(3,0,chunks[0]);P.receive({t:'r_cancel',id:3});S.list(x=>{assert.equal(x[0].bytes,S.bytes(text));orig=x[0];});
start(4);chunk(4,0,chunks[0]);chunk(4,1,chunks[1]);P.receive({t:'r_end',id:4});assert.equal(last().t,'r_done');S.list(x=>{assert.equal(x.length,1);assert.equal(files[x[0].uri],text);orig=x[0];});
start(5);const realNow=Date.now;const later=realNow()+21000;Date.now=()=>later;Object.values(timers).forEach(fn=>fn());Date.now=realNow;assert.equal(last().reason,'timeout');
start(6,'新章节');chunk(6,0,'新');writeFail=true;chunk(6,1,'章节');assert(last().reason.startsWith('storage:'));writeFail=false;S.list(x=>{assert.equal(x[0].bytes,S.bytes(text));orig=x[0];});
P.receive({t:'r_bookmarks_set',id:7,items:[{book,ch:0,p:0},{book,ch:0,p:0}]});assert.equal(last().count,1);P.receive({t:'r_bookmarks_req',id:8});assert.equal(last().items.length,1);
assert.equal(S.bytes('😀'),4);assert.equal(S.bytes('\ud800'),-1);assert.deepEqual(S.rows(text),['甲乙','　','😀XYZ']);
console.log('protocol duplicate ready/ack/done, sequence/hash, cancellation, timeout, persistence/readback, failed write non-destructive, dedup bookmarks, paragraph/surrogate PASS');
P.receive({t:'r_status_req',id:9});assert.deepEqual(last(),{t:'r_status',id:9,sync:1,usedBytes:S.bytes(text),freeBytes:-1,totalBytes:-1,capacityKnown:false,build:"1.0.44-packetfiles",stage:"build_1_0_44_packetfiles"});
const query={t:'r_have_req',id:10,book,ch:0,h:S.hash(text),bytes:S.bytes(text)};
P.receive(query);assert.equal(last().committed,true);
P.receive({...query,id:11,h:0});assert.equal(last().committed,false);
P.receive({...query,id:12,ch:9});assert.equal(last().committed,false);
const P2=load('common/ReaderProtocol.js').create(m=>messages.push(m),()=>{},()=>{});
P2.receive({t:'r_end',id:4});drainFast();assert.equal(last().t,'r_done');assert.equal(last().id,4);
const damaged=orig.n>1?orig.uri+'_p0':orig.uri,good=files[damaged];files[damaged]='故障';S.have(query,ok=>assert.equal(ok,false));drainFast();P2.receive({t:'r_end',id:4});drainFast();assert.equal(last().t,'r_error');
readFail=true;S.have(query,ok=>assert.equal(ok,false));readFail=false;files[damaged]=good;
const glyphs=S.glyphs('甲😀乙');assert.deepEqual(glyphs,['甲','😀','乙']);
const sample='甲乙丙丁戊己庚辛壬癸\n\n😀XYZ';
assert.deepEqual(S.rows(sample),['甲乙丙丁戊己庚辛壬','癸','　','😀XYZ']);
console.log('status unknown and indexed bytes, committed query hash/size plus corruption/missing/failure, persistent receipt replay, variable row boundaries and surrogate PASS');
let route, routeParams, exits=0;
mods['@system.router']={replace(options){ route=options.uri;routeParams=options.params; }};
mods['@system.battery']={getStatus(o){o.success({level:0.76});}};
mods['@system.app']={terminate(){exits++;}};
function drain(){
  drainFast();
  for(let n=0;n<15;n++){
    const ids=Object.keys(timers);
    if(!ids.length)return;
    if(ids.length===1 && timers[ids[0]].isSystem)return;
    for(const id of ids){
      const fn=timers[id];delete timers[id];if(fn)fn();drainFast();
    }
  }
  throw Error('unbounded timer');
}
const opts=load('pages/index/index.js'),ui=Object.assign({},opts,opts.data);
ui.onInit();assert(ui.home);
ui.resume();assert(ui.loading);drain();assert(ui.message);ui.back();assert(ui.home);
ui.library();assert(ui.loading);ui.back();drain();assert(ui.home);
ui.library();drain();assert.equal(ui.title,'书架');
ui.one();assert.equal(ui.title,'目录');ui.one();assert(ui.loading);
drain();assert(ui.reading);assert.equal(ui.r0,'甲乙');assert.equal(ui.r1,'　');assert.equal(ui.r2,'😀XYZ');
ui.openMenu();assert(ui.menu);ui.menuRead();assert(ui.reading);ui.openMenu();ui.library();drain();assert.equal(ui.title,'书架');
ui.back();ui.resume();drain();assert(ui.reading);ui.openMenu();ui.main();assert(ui.home);
ui.marks();drain();assert(ui.listing);assert.equal(ui.title,'书签');ui.one();drain();assert(ui.reading);
ui.back();ui.back();ui.back();assert(ui.home);
ui.settings();assert.equal(route,'pages/settings/index');ui.back();assert.equal(exits,1);
const hml=fs.readFileSync(path.join(root,'pages/index/index.hml'),'utf8');
for(const [,fn] of hml.matchAll(/on(?:click|swipe|longpress)="(\w+)"/g))assert.equal(typeof ui[fn],'function',fn);
for(const [,key] of hml.matchAll(/{{(\w+)}}/g))assert(key in opts.data,key);
assert.deepEqual(Array.from(hml.matchAll(/class="label">([^<]+)/g),m=>m[1]),['续读','书架','书签','设置']);
assert(hml.includes('<progress'));
console.log('actual library entry, native chapter lines/blank row, menu ordering and HML bindings PASS');

const mixed='Quantstrato Reader GT3 测试签名私有备份，包名：com.quantstrato.linkdirect。😀'.repeat(90);
const lines=S.rows(mixed);
assert(lines[0].startsWith('Quantstrato'));
assert.equal(lines.join(''),mixed);
assert(lines.every(line=>!/[\uD800-\uDBFF]$/.test(line)));
assert.equal(S.mapPage(mixed,lines,4,3),4);
const migrated=S.mapPage(mixed,lines,4,2);
assert(lines.slice(0,migrated*6).join('').length<=192);
assert(lines.slice(0,(migrated+1)*6).join('').length>192);
const newTitle='第一章 雾中的花园和一封来信';
P.receive({...query,id:21,ct:newTitle});assert.equal(last().committed,false);
P.receive({t:'r_start',id:22,book,title:'书名',ch:0,ct:newTitle,parts:2,chars:text.length,bytes:S.bytes(text),h:S.hash(text)});
chunk(22,0,chunks[0]);chunk(22,1,chunks[1]);P.receive({t:'r_end',id:22});assert.equal(last().t,'r_done');
P.receive({...query,id:23,ct:newTitle});assert.equal(last().committed,true);
S.list(x=>{assert.equal(x[0].bytes,S.bytes(text));orig=x[0];});
ui.onInit();ui.library();drain();ui.one();assert(ui.item0.includes('雾中的花园'));ui.one();drain();assert(ui.title.includes('雾中的花园'));
ui.nextTitle();const beginning=ui.title;ui.nextTitle();assert.equal(beginning+ui.title,newTitle);
ui.addMark();S.marks(a=>assert(a.some(m=>m.v===3)));
console.log('PASS mixed text, prior pagination, metadata-only title refresh and long titles');

mods['@system.brightness']={};
const config=JSON.parse(fs.readFileSync(path.join(root,'../../config.json'),'utf8'));
assert.equal(config.app.vendor,'QuantStrato');
for(const route of config.module.js[0].pages){
  const markup=fs.readFileSync(path.join(root,route+'.hml'),'utf8');
  const css=fs.readFileSync(path.join(root,route+'.css'),'utf8');
  const page=load(route+'.js');
  for(const [,fn] of markup.matchAll(/on(?:click|swipe|longpress)="(\w+)"/g))assert.equal(typeof page[fn],'function',fn);
  for(const [,key] of markup.matchAll(/{{(\w+)}}/g))assert(key in page.data,key);
  for(const [,name] of markup.matchAll(/class="(\w+)"/g))assert(css.includes('.'+name),name);
  for(const [,resource] of markup.matchAll(/src="([^"]+)"/g)){
    const src=resource.startsWith('{{')?page.data[resource.slice(2,-2)]:resource;
    assert(fs.existsSync(path.join(root,src)),src);
  }
  assert(markup.includes('<progress') && css.includes('color:#288cff'));
}
const settings=load('pages/settings/index.js');
const panel=Object.assign({},settings,settings.data);
panel.onInit();assert(panel.ready);assert.equal(panel.free,'剩余空间未知');
assert.equal(panel.used,'正文 '+S.bytes(text)+' B');
panel.openAbout();assert(panel.about);panel.github();assert(panel.qr);
panel.swipe({direction:'right'});assert(panel.about);panel.back();assert(panel.settings);
panel.connect();assert.equal(route,'pages/link/index');panel.back();assert.equal(route,'pages/index/index');
let callback;
global.requireModule=()=>({getAvailableStorage(options){callback=options.success;}});
panel.refresh();assert(panel.busy);callback({availableStorage:1048576});assert.equal(panel.free,'剩余 1 MiB');
panel.refresh();callback({availableStorage:0});assert.equal(panel.free,'剩余 0 B');
panel.refresh();drain();callback({availableStorage:2048});assert.equal(panel.free,'剩余空间未知');
panel.onDestroy();delete global.requireModule;
ui.onInit();ui.library();ui.onDestroy();drain();assert(!ui.listing);
console.log('PASS menu, resume, route bindings, images, cancellation, storage and QR navigation');

const reading = load('common/Reading.js');
const range = Array.from({length:51},(_,i)=>({book,ch:189+i,chars:105,count:100}));
range.push({book:'AnotherBook',ch:199,chars:10000});
let stats=reading.summary(range,book,{read:{1:1000,189:1000,190:500,240:1000}});
assert.deepEqual(stats,{total:51,ranges:['190–240'],chars:5100,completed:1,percent:2});
range.splice(5,1);
assert.deepEqual(reading.summary(range,book,{read:{}}).ranges,['190–194','196–240']);
const settingsView=Object.assign({},settings,settings.data);
settingsView.onInit();settingsView.turnOptions();assert(settingsView.turns);
settingsView.shorter();settingsView.toggle();
assert.deepEqual(JSON.parse(kv.qr_turn),{enabled:true,seconds:14});
settingsView.back();assert(settingsView.settings);settingsView.onDestroy();
kv.qr_turn=JSON.stringify({enabled:true,seconds:5});
const longText='甲乙丙丁戊己庚辛壬癸'.repeat(55);
commit(W,{book,ch:0,id:200,title:'书名',ct:'章节',h:S.hash(longText),chars:longText.length,bytes:S.bytes(longText)},longText,assert);
kv['qr_art_'+book]='736';
const savedNow=Date.now;
let now=10000;
Date.now=()=>now;
function tickOne(){
 const id=Object.keys(timers)[0];assert(id,'missing timer');
 const callback=timers[id];delete timers[id];callback();drainFast();
}
ui.onInit();ui.library();drain();assert(ui.shelf);
assert(ui.cover0Default&&!ui.cover0Custom);
const detailPage=load('pages/detail/index.js');
function enterDetail(index=0){
 if(index===0)ui.firstDetails();else ui.secondDetails();
 assert.equal(route,'pages/detail/index');const params=routeParams;ui.onDestroy();
 Object.assign(detailPage,detailPage.data,params);detailPage.onInit();drain();assert(detailPage.details);
}
function returnShelf(){
 assert.equal(route,'pages/index/index');const params=routeParams;detailPage.onDestroy();
 Object.assign(ui,ui.data,params||{});ui.onInit();drain();
}
enterDetail();assert(detailPage.countText.includes('550'));
detailPage.back();returnShelf();ui.one();ui.one();
while(ui.loading)tickOne();
assert.equal(ui.countdown,'5s');
now+=2000;tickOne();assert.equal(ui.countdown,'3s');
ui.next();assert.equal(ui.countdown,'5s');assert.equal(JSON.parse(kv.qr_progress_v1).p,1);
now+=5000;tickOne();assert.equal(JSON.parse(kv.qr_progress_v1).p,2);
ui.openMenu();assert(!ui.countdown);assert.equal(Object.keys(timers).length,0);
ui.toggleTurn();assert(ui.reading&&!ui.countdown);assert(JSON.parse(kv.qr_turn).enabled);
ui.openMenu();ui.toggleTurn();assert.equal(ui.countdown,'5s');
ui.onHide();assert.equal(Object.keys(timers).length,0);ui.onShow();assert.equal(ui.countdown,'5s');
ui.openMenu();kv.qr_turn=JSON.stringify({enabled:false,seconds:5});
ui.toggleTurn();assert(ui.menu);assert.equal(ui.turnHelp,'请先在设置中开启');
ui.menuContents();assert(ui.chapterList);
ui.chapterSearch();assert(ui.searching);ui.key9();ui.searchChapter();
assert(ui.searching&&ui.searchNote==='本机未收录该章');ui.searchDelete();ui.key1();ui.searchChapter();
drain();assert(ui.reading&&!ui.countdown);
ui.back();assert.equal(Object.keys(timers).length,0);ui.onDestroy();Date.now=savedNow;
const thumbnail='23e'.repeat(432),thumbnailHash=S.hash(thumbnail),drawn=[];
files['internal://app/qr_cover_'+book+'_'+thumbnailHash+'.txt']=thumbnail;
kv['qr_art_'+book]='r'+thumbnailHash;
ui.$refs={cover0:{getContext(){return {fillRect(...rect){drawn.push([this.fillStyle,...rect]);}};}}};
ui.onInit();ui.library();drain();
assert(ui.cover0Pixels&&!ui.cover0Default);assert.equal(drawn.length,24);
assert.deepEqual(drawn[0],['#2233ee',0,0,108,6]);
delete ui.$refs;ui.library();drain();assert(ui.cover0Default&&!ui.cover0Pixels);
ui.onDestroy();
console.log('PASS shelf covers, book-only statistics, split ranges, persisted timer, reset, pause, hide, exit');

const originalGet=mods['@system.storage'].get;
const originalSet=mods['@system.storage'].set;
let lateRead,writes=0;
delete kv.qr_marks_v1;
mods['@system.storage'].get=function(o){
 if(o.key==='qr_marks_v1'||o.key==='wr_bookmarks_v1'){lateRead=o.success;return;}
 originalGet(o);
};
mods['@system.storage'].set=function(o){
 if(o.key==='qr_marks_v1'){writes++;return;}
 originalSet(o);
};
function finishBookmarkReads(){
 for(let i=0;i<2;i++){
  const ids=Object.keys(timers);
  for(const id of ids){const fn=timers[id];delete timers[id];if(fn)fn();}
 }
}
P.receive({t:'r_bookmarks_req',id:301});finishBookmarkReads();
assert.deepEqual(last(),{t:'r_bookmarks',id:301,items:[]});
const before=messages.length;lateRead('[{"book":"Book1234","ch":1,"p":0}]');
assert.equal(messages.length,before);
P.receive({t:'r_bookmarks_set',id:302,items:[]});finishBookmarkReads();
assert.deepEqual(last(),{t:'r_bookmarks_ack',id:302,count:0});assert.equal(writes,0);
P.receive({t:'r_bookmarks_set',id:303,items:[{book,ch:0,p:0}]});finishBookmarkReads();
assert.deepEqual(last(),{t:'r_error',id:303,reason:'storage'});assert.equal(writes,0);
mods['@system.storage'].get=o=>o.success(kv[o.key]||o.default||'');
P.receive({t:'r_bookmarks_set',id:304,items:[{book,ch:0,p:0}]});finishBookmarkReads();
assert.deepEqual(last(),{t:'r_error',id:304,reason:'storage'});assert.equal(writes,1);
mods['@system.storage'].set=originalSet;
P.receive({t:'r_bookmarks_set',id:305,items:[{book,ch:0,p:0}]});
assert.deepEqual(last(),{t:'r_bookmarks_ack',id:305,count:1});
mods['@system.storage'].get=originalGet;
console.log('PASS missing bookmark callbacks, empty merge, write timeout and first bookmark');

const replay=load('common/ReaderProtocol.js').create(m=>messages.push(m),()=>{},()=>{});
const replayRaw=replay.receive;replay.receive=m=>{replayRaw(m);drainFast();};
const batchBook='Batch1234';
const first='第一章',second='第二章';
replay.receive({t:'r_batch',id:8001,book:batchBook,title:'测试书',chs:[0,1],bytes:S.bytes(first)+S.bytes(second),art:0,hash:0});
for(const [ch,body] of [[0,first],[1,second]]){
 const meta={t:'r_start',id:8100,book:batchBook,title:'测试书',ch,ct:'第'+ch+'章',batch:8001,parts:1,chars:body.length,bytes:S.bytes(body),h:S.hash(body)};
 replay.receive(meta);assert.equal(last().t,'r_ready');
 replay.receive({t:'r_data',id:8100,i:0,s:body,h:S.hash(body)});assert.equal(last().t,'r_ack');
 replay.receive({t:'r_end',id:8100});assert.equal(last().t,'r_done');
}
replay.receive({t:'r_finish',id:8200,batch:8001,count:2,bytes:S.bytes(first)+S.bytes(second)});
assert.equal(last().t,'r_finished');
console.log('PASS successive distinct chapters with a repeated request ID');

mods['@system.file'].delete=o=>{delete files[o.uri];o.success();};
ui.onInit();ui.library();drain();assert(ui.shelf);
ui.next();enterDetail();assert.equal(detailPage.detailTitle,'腕上时光');
detailPage.askDelete();assert(detailPage.confirming);detailPage.back();assert(detailPage.details);
detailPage.back();returnShelf();assert.equal(ui.item0,'腕上时光');ui.one();ui.one();drain();assert(ui.reading);
ui.openMenu();ui.library();drain();ui.next();enterDetail();
detailPage.askDelete();detailPage.deleteBook();drain();returnShelf();assert(ui.shelf&&ui.has1);
enterDetail();detailPage.askDelete();writeFail=true;detailPage.deleteBook();drain();writeFail=false;
assert(detailPage.message);detailPage.library();returnShelf();assert(ui.shelf);
enterDetail();detailPage.askDelete();detailPage.deleteBook();drain();returnShelf();
assert(ui.shelf&&!ui.has1);assert.equal(ui.item0,'测试书');
enterDetail();detailPage.askDelete();detailPage.deleteBook();drain();returnShelf();
assert(ui.empty);ui.onDestroy();ui.onInit();ui.library();drain();assert(ui.empty);
console.log('PASS sample read, cancel, delete, failed write, restart');

commit(W,{book,ch:0,id:508,title:'重传',ct:'章节',h:S.hash(text),chars:text.length,bytes:S.bytes(text)},text,assert);
ui.onInit();ui.library();drain();assert(ui.shelf&&ui.item0==='重传'&&!ui.has1);
ui.one();ui.one();drain();assert(ui.reading&&ui.r0==='甲乙');ui.onDestroy();
console.log('PASS reimport of a removed book');
