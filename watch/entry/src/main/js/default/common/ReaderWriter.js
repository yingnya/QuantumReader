import Core from './ReaderStorageCore.js';
var base='internal://app/',TEXT_LIMIT=2048,INDEX_LIMIT=3500;
var fault=Core.fault,bytes=Core.bytes,int=Core.int,partUri=Core.partUri,erase=Core.erase,eraseChapter=Core.eraseChapter,boundedRead=Core.boundedRead,boundedWrite=Core.boundedWrite,list=Core.list,safeClear=Core.safeClear;
var writeSerial=0;
function stage(meta){
 return {uri:base+'qr_'+meta.book+'_'+meta.ch+'_'+meta.id+'_'+Date.now()+'_'+(++writeSerial),meta:meta,n:0,closed:false,publishing:false};
}
function discard(st){
 if(st.closed)return;st.closed=true;st.resume=null;
 if(st.publishing)return;
 erase(st.uri);for(var i=0;i<=st.n;i++)erase(st.uri+'_p'+i);
}
// Native callback transitions are never reentrant. Retain a one-shot resume
// so an exact transport retry can drive a lost/late scheduled event safely.
function defer(st,phase,work,fail,ms){
 st.phase=phase;
 function run(){if(st.closed||st.resume!==run)return;st.resume=null;work();}
 st.resume=run;
 try{setTimeout(run,ms||20);}catch(e){st.resume=null;fail(false,fault(phase,-4));}
}
function resume(st){if(st&&!st.closed&&st.resume)st.resume();}
// Each transport packet is one independent final-size file. Every packet,
// including the final one, follows exactly the same native callback path.
function push(st,s,cb){
 if(st.closed||!int(st.meta.parts,1,256)||st.n>=st.meta.parts||bytes(s)<1||bytes(s)>TEXT_LIMIT){cb(false,fault('part_size',-3));return;}
 var i=st.n,p=partUri(st.uri,i,st.meta.parts);
 function verify(e){
  if(st.closed){erase(p);return;}
  defer(st,'part_read_schedule_'+i,function(){
   st.phase='part_read_'+i;
   boundedRead(p,st.phase,function(t){
    if(st.closed){erase(p);return;}if(t!==s){cb(false,e||fault('part_verify_'+i,-3));return;}st.n++;st.phase='part_ok';cb(true);
   },function(err){cb(false,e||err);});
  },cb);
 }
 st.phase='part_write_'+i;
 boundedWrite(p,s,false,'part_write_'+i,function(){verify();},verify);
}
function prepareStage(st,cb,plan){
 Core.prepare(st.meta,function(x,e){if(st.closed)return;if(!x){cb(false,e);return;}st.index=x;cb(true);},plan);
}
// The exact target page and old entry were resolved before the first body
// chunk. No directory enumeration or whole chapter allocation on final ACK.
function publish(st,cb,progress){
 var meta=st.meta,uri=st.uri,n=st.n,index=st.index;
 if(st.closed||!index){cb(false,fault('catalog_prepare',-3));return;}
 var x={id:meta.id,book:meta.book,ch:meta.ch,title:meta.title,ct:meta.ct,uri:uri,h:meta.h,bytes:meta.bytes,chars:meta.chars,count:int(meta.count,1,meta.chars)?meta.count:meta.chars};
 if(n>1)x.n=n;
 var line='\n'+JSON.stringify(x)+'\n';
 if(bytes(line)>TEXT_LIMIT||index.size+bytes(line)>INDEX_LIMIT){cb(false,fault('catalog_record',-3));return;}
 st.publishing=true;Core.invalidate();st.phase='catalog_write';if(progress)progress(2,st.phase);
 function verify(err){
  if(st.closed)return;if(progress)progress(3,'catalog_verify_schedule');
  defer(st,'catalog_verify_schedule',function(){
   st.phase='catalog_verify';if(progress)progress(4,st.phase);
   boundedRead(index.u,st.phase,function(text){
    if(st.closed)return;if(text.indexOf(line)<0){cb(false,err||fault('catalog_verify',-3));return;}
    Core.advanceCatalog(index,bytes(line),meta.ch);st.index=null;st.closed=true;st.phase='catalog_ok';if(index.old&&index.old.uri!==uri)eraseChapter(index.old);cb(true);
   },function(e){cb(false,e);});
  },cb);
 }
 boundedWrite(index.u,line,true,'catalog_write',function(){verify();},verify);
}
function finishStage(st,cb,progress){
 var done=false,t=setTimeout(function(){end(false,fault(st.phase||'commit_timeout',-2));},20000);
 function end(ok,e){if(done)return;done=true;safeClear(t);if(!ok)discard(st);cb(ok,e);}
 try{if(st.n!==st.meta.parts){end(false,fault('part_count',-3));return;}defer(st,'catalog_start_schedule',function(){try{publish(st,end,progress);}catch(e){end(false,fault(st.phase||'commit_exception',-4));}},end,50);}catch(e){end(false,fault('commit_exception',-4));}
}
export default {stage:stage,push:push,discard:discard,finishStage:finishStage,prepareStage:prepareStage,resume:resume};
