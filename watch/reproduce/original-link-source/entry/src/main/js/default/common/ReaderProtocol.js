import Store from './ReaderSyncCore.js';
import SyncBatch from './SyncBatch.js';
function create(send,notify,screen,view){
 var batch=SyncBatch.create(send,view||function(){},screen);
 var active=null,last=null,lastAck=null,timer=null;
 var BUILD="1.0.44-packetfiles";
 function sendError(id,why,e){var m={t:'r_error',id:id,reason:why};if(e){m.stage=e.stage;m.code=e.code;}send(m);}
 function safeScreen(on){try{screen(on);}catch(e){}}
 function disarm(){try{if(timer!==null)clearTimeout(timer);}catch(e){}timer=null;}
 function stop(){disarm();if(active)Store.discard(active.st);active=null;if(!batch.busy())safeScreen(false);}
 function fail(id,why,e){if(active&&active.meta.id===id&&!active.committing){stop();batch.fail(why);}try{notify(e?why+' '+e.stage+' '+e.code:why);}catch(e){}sendError(id,why,e);if(e)try{Store.set('qr_diag',String(id)+':'+e.stage+':'+e.code);}catch(x){}}
 function watchdog(){timer=null;if(!active||active.committing)return;var left=20000-(Date.now()-active.lastAt);if(left<=0){var s=active.st.phase;if(active.writing&&s)fail(active.meta.id,'storage:'+s+':-2',{stage:s,code:-2});else fail(active.meta.id,'timeout');}else timer=setTimeout(watchdog,left);}
 function arm(){if(!active)return;active.lastAt=Date.now();if(timer===null)timer=setTimeout(watchdog,20000);}
 function valid(m){return Store.int(m.id,1,9007199254740991);}
 function same(a,b){return a.book===b.book&&a.ch===b.ch&&a.title===b.title&&a.ct===b.ct&&a.parts===b.parts&&a.chars===b.chars&&a.bytes===b.bytes&&a.h===b.h;}
 function committed(meta,ack,announce){
  // Durable content has already been verified. Commit cursor and publish the
  // small receipt before any display update, with timer/screen isolated.
  last={t:'r_done',id:meta.id,book:meta.book,ch:meta.ch,bytes:meta.bytes,h:meta.h};
  lastAck=ack||null;
  try{batch.commit(meta);}catch(e){}
  if(active&&active.meta.id===meta.id){active=null;disarm();}
  if(announce)send(last);
  if(!batch.busy()){try{batch.afterCommit(meta);notify('保存成功',100);}catch(e){}safeScreen(false);}
 }
 function reconcile(m,ok){
  if(!ok)return;
  var x=batch.expected(m);
  if(!x)return;
  var a=active&&active.meta.id===x.id&&active.meta.book===x.book&&active.meta.ch===x.ch?active:null;
  committed(a?a.meta:x,a?a.finalAck:null);
 }
 function replayEnd(m){
  if(last&&last.id===m.id&&(!active||active.meta.id!==m.id)){send(last);return;}
  if(active&&active.meta.id===m.id){
   var a=active,id=m.id;
   if(a.committing){send({t:'r_saving',id:id,done:1,total:4,stage:'commit_wait'});Store.resume(a.st);return;}
   if(a.writing||!a.finalAck||a.n!==a.meta.parts||a.chars!==a.meta.chars||a.bytes!==a.meta.bytes||a.h!==a.meta.h){fail(id,'integrity');return;}
   a.committing=true;a.parts.length=0;
   send({t:'r_saving',id:id,done:1,total:4,stage:'commit_enter'});disarm();
   // The writer defers catalog start and verify to independent timer turns.
   Store.finishStage(a.st,function(ok,e){
    if(active!==a)return;if(!ok){a.committing=false;fail(id,'storage:'+e.stage+':'+e.code,e);return;}
    committed(a.meta,a.finalAck,true);
   },function(done,stage){if(active===a)send({t:'r_saving',id:id,done:done,total:4,stage:stage});});
   return;
  }
  Store.receipt(m.id,function(r){if(r)send(r);else sendError(m.id,'no_session');});
 }
 function receive(m){
 if(!valid(m))return;
 if(m.t==='r_end'){replayEnd(m);return;}
 if(m.t==='r_abort'&&active&&m.batch===active.meta.batch&&!active.committing)stop();
 if(batch.receive(m))return;
 if(m.t==='r_status_req'){
  Store.status(function(n){
   send({t:'r_status',id:m.id,sync:1,usedBytes:n,freeBytes:-1,totalBytes:-1,capacityKnown:false,build:BUILD,stage:'build_1_0_44_packetfiles'});
  });
  return;
 }
 if(m.t==='r_have_req'){
  if(!Store.book(m.book)||!Store.int(m.ch,0,1000000)||!Store.int(m.h,0,4294967295)||!Store.int(m.bytes,1,36000)){
   sendError(m.id,'metadata');return;
  }
  var expected=batch.expected(m);
  Store.have(expected||m,function(ok,e){
   if(e){sendError(m.id,e.code===-2?'storage_query_timeout':'storage:'+e.stage+':'+e.code,e);return;}
   if(expected){try{reconcile(m,ok);}catch(e){sendError(m.id,'storage:have_reconcile:-4');return;}}
   send({t:'r_have',id:m.id,book:m.book,ch:m.ch,h:m.h,bytes:m.bytes,committed:ok});
  },!expected);
  return;
 }
 if(m.t==='r_bookmarks_req'){
  Store.marks(function(a){
   send({t:'r_bookmarks',id:m.id,items:a});
  });
  return;
 }
 if(m.t==='r_bookmarks_set'){
  if(!Array.isArray(m.items)||m.items.length>10){sendError(m.id,'marks');return;}
  for(var k=0;k<m.items.length;k++)if(!Store.validMark(m.items[k])){sendError(m.id,'marks');return;}
  if(!active)notify('同步书签',35);
  Store.mergeMarks(m.items,function(ok,n){
   if(!active)notify(ok?'书签已同步':'同步失败',ok?100:0);
   if(ok)send({t:'r_bookmarks_ack',id:m.id,count:n});else sendError(m.id,'storage');
  });
  return;
 }
 if(m.t==='r_start'){
  if(!Store.book(m.book)||typeof m.title!=='string'||m.title.length<1||m.title.length>100||typeof m.ct!=='string'||m.ct.length>100||!Store.int(m.ch,0,1000000)||!Store.int(m.parts,1,256)||!Store.int(m.chars,1,12000)||!Store.int(m.bytes,1,36000)||!Store.int(m.h,0,4294967295)){sendError(m.id,'metadata');return;}
  if(active){if(active.meta.id===m.id&&same(active.meta,m)&&!active.committing){arm();if(active.ready)send({t:'r_ready',id:m.id});}else sendError(m.id,'busy');return;}
  if(last&&last.id===m.id&&last.book===m.book&&last.ch===m.ch&&last.bytes===m.bytes&&last.h===m.h){
   var saved=last;Store.have(m,function(ok){if(ok)send(saved);else sendError(m.id,'storage');});return;
  }
  if(!batch.expect(m)){sendError(m.id,'任务不匹配 '+batch.mismatch(m));return;}
  // A new accepted chapter proves the prior stop-and-wait receipt was received.
  last=null;lastAck=null;m.started=Date.now();
  var a=active={meta:m,st:Store.stage(m),parts:[],n:0,chars:0,bytes:0,h:0,writing:false,committing:false,ready:false};safeScreen(true);arm();
  Store.prepareStage(a.st,function(ok,e){if(active!==a)return;if(!ok){fail(m.id,'storage:'+e.stage+':'+e.code,e);return;}a.ready=true;send({t:'r_ready',id:m.id});arm();try{batch.progress(m,0);notify('开始接收',0);}catch(e){}},batch.plan());
  return;
 }
 if(!active||active.meta.id!==m.id){
  if(m.t==='r_data'&&last&&last.id===m.id&&lastAck&&lastAck.i===m.i&&lastAck.h===m.h&&typeof m.s==='string'&&lastAck.chars===m.s.length&&lastAck.bytes===Store.bytes(m.s)&&Store.hash(m.s)===m.h){send({t:'r_ack',id:m.id,i:m.i});return;}
  sendError(m.id,'no_session');return;
 }
 var a=active;
 if(m.t==='r_cancel'){if(!a.committing){stop();batch.fail('已取消');notify('已取消');}else sendError(m.id,'committing');return;}
 if(a.committing)return;
 if(m.t==='r_data'){
  if(!a.ready){sendError(m.id,'preparing');return;}
  var b=typeof m.s==='string'?Store.bytes(m.s):-1;
  if(!Store.int(m.i,0,a.meta.parts-1)||b<1||b>2048||m.s.length<1||m.s.length>12000||!Store.int(m.h,0,4294967295)||Store.hash(m.s)!==m.h||m.i>a.n){fail(m.id,'chunk');return;}
  if(m.i<a.n){
   if(a.parts[m.i]!==m.h+':'+m.s.length+':'+b){fail(m.id,'duplicate');return;}
   send({t:'r_ack',id:m.id,i:m.i});return;
  }
  if(a.writing){if(a.pending!==m.h+':'+m.s.length+':'+b)fail(m.id,'duplicate');else Store.resume(a.st);return;} // pending retry
  if(a.chars+m.s.length>a.meta.chars||a.bytes+b>a.meta.bytes){fail(m.id,'length');return;}
  a.writing=true;a.pending=m.h+':'+m.s.length+':'+b;arm();
  var i=m.i,chars=m.s.length,h=m.h,nextHash=Store.hash(m.s,a.h),id=m.id;
  Store.push(a.st,m.s,function(ok,e){
   if(active!==a)return;a.writing=false;
   if(!ok){fail(id,'storage:'+e.stage+':'+e.code,e);return;}
   a.parts.push(a.pending);a.pending='';a.n++;a.chars+=chars;a.bytes+=b;a.h=nextHash;
   m.s='';
   if(a.n===a.meta.parts){
    if(a.chars!==a.meta.chars||a.bytes!==a.meta.bytes||a.h!==a.meta.h){fail(id,'integrity');return;}
    a.finalAck={i:i,h:h,chars:chars,bytes:b};
   }
   send({t:'r_ack',id:id,i:i});arm();
   try{batch.progress(a.meta,a.bytes);if(!a.meta.batch)notify('接收 '+a.n+'/'+a.meta.parts,Math.floor(90*a.n/a.meta.parts));}catch(e){}

  });return;
 }
 }
 return {receive:receive,stop:function(){batch.stop();if(active&&!active.committing){stop();}},busy:function(){return !!active||batch.busy();}};
}
export default {create:create};
