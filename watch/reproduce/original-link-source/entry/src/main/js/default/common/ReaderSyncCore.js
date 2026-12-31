import file from '@system.file';
import storage from '@system.storage';
var base='internal://app/', catalog=base+'qr_catalog_v1', maxCh=512;
function hash(s,h){h=h||0;for(var i=0;i<s.length;i++)h=(h*31+s.charCodeAt(i))>>>0;return h;}
function bytes(s){var b=0;for(var i=0;i<s.length;i++){var c=s.charCodeAt(i);if(c>=55296&&c<=56319){if(i+1>=s.length||s.charCodeAt(i+1)<56320||s.charCodeAt(i+1)>57343)return -1;i++;b+=4;}else if(c>=56320&&c<=57343)return -1;else b+=c<128?1:c<2048?2:3;}return b;}
function int(n,a,b){return typeof n==='number'&&isFinite(n)&&n%1===0&&n>=a&&n<=b;}
function book(s){if(typeof s!=='string'||s.length<8||s.length>24)return false;for(var i=0;i<s.length;i++){var c=s.charCodeAt(i);if(!((c>=48&&c<=57)||(c>=65&&c<=90)||(c>=97&&c<=122)))return false;}return true;}
function read(uri,ok,fail){try{file.readText({uri:uri,success:function(d){ok(d.text||'');},fail:fail});}catch(e){fail('',-4);}}
function write(uri,s,append,ok,fail){try{file.writeText({uri:uri,text:s,append:append,success:ok,fail:fail});}catch(e){fail('',-4);}}
// API6 readText default/max 4096 bytes (error 302). Keep both chapter files
// and new catalog pages below that ceiling; legacy data remains readable.
var TEXT_LIMIT=2048, INDEX_LIMIT=3500;
function fault(stage,code){return {stage:stage,code:typeof code==='number'?code:-1};}
function safeClear(t){try{clearTimeout(t);}catch(e){}}
function bounded(method,uri,s,append,stage,ok,fail){
 var done=false,timer=setTimeout(function(){end(false,-2);},3000);
 function end(success,v){if(done)return;done=true;safeClear(timer);if(success){try{ok(v);}catch(e){fail(fault(stage,-4));}}else fail(fault(stage,v));}
 if(method==='read')read(uri,function(t){end(true,t);},function(d,c){end(false,c);});
 else write(uri,s,append,function(){end(true);},function(d,c){end(false,c);});
}
function boundedRead(uri,stage,ok,fail){bounded('read',uri,'',false,stage,ok,fail);}
function boundedWrite(uri,s,append,stage,ok,fail){bounded('write',uri,s,append,stage,ok,fail);}
function partUri(uri,i,n){return n>1?uri+'_p'+i:uri;}
function chapterScan(x,ok,fail){
 var n=x.n===undefined?1:x.n;
 if(!int(n,1,256)){fail(fault('chapter_parts',-3));return;}
 var i=0,total=0,chars=0,h=0;
 function next(){
  if(i===n){if(chars!==x.chars||total!==x.bytes||h!==x.h){fail(fault('chapter_verify',-3));return;}ok();return;}
  boundedRead(partUri(x.uri,i,n),'chapter_read_'+i,function(t){
   var b=bytes(t);if(b<1||(n>1&&b>TEXT_LIMIT)||total+b>x.bytes){fail(fault('chapter_part_'+i,-3));return;}
   h=hash(t,h);chars+=t.length;total+=b;i++;if(i===n)next();else setTimeout(next,20);
  },fail);
 }
 next();
}

function erase(uri){try{if(file.delete)file.delete({uri:uri,success:function(){},fail:function(){}});}catch(e){}}
function eraseChapter(x){var n=x.n||1;if(!int(n,1,256))return;for(var i=0;i<n;i++)erase(partUri(x.uri,i,n));}
// Legacy oversized catalog only: binary UTF8 chunks, decode complete lines.
// Small existing catalogs always use the original text route.
function catalogRead(uri,ok,fail){
 function large(){
  if(!file.readArrayBuffer){fail(fault('catalog_legacy',302));return;}
  var pos=0,out='',line='',hex='0123456789ABCDEF';
  function next(){
   if(pos>131072){fail(fault('catalog_legacy',302));return;}
   var done=false,t=setTimeout(function(){bad('',-2);},3000);
   function bad(d,c){if(done)return;done=true;safeClear(t);fail(fault('catalog_legacy',c));}
   try{file.readArrayBuffer({uri:uri,position:pos,length:TEXT_LIMIT,success:function(d){
    if(done)return;done=true;safeClear(t);
    try{var a=d.buffer;if(!a||a.length>TEXT_LIMIT)throw 1;
     for(var i=0;i<a.length;i++){var c=a[i];if(c===10){out+=decodeURIComponent(line)+'\n';line='';}else line+='%'+hex.charAt(c>>4)+hex.charAt(c&15);}
     pos+=a.length;if(a.length<TEXT_LIMIT){ok(out+decodeURIComponent(line));return;}setTimeout(next,20);
    }catch(e){fail(fault('catalog_legacy',-3));}
   },fail:bad});}catch(e){bad('',-4);}
  }
  next();
 }
 boundedRead(uri,'catalog_read',function(s){if(bytes(s)>=4093||bytes(s)<0)large();else ok(s);},function(e){if(e.code===302)large();else fail(e);});
}
function segment(n){return n===0?catalog:base+'qr_catalog_v2_'+n;}
function list(cb){
 var entries=[],lookup={},part=0,found=false;
 function next(){
  if(part>512){cb(entries,found,segment(part),fault('catalog_limit',-3));return;}
  catalogRead(segment(part),function(s){
   found=true;var lines=s.split('\n');
   for(var i=0;i<lines.length;i++){if(!lines[i])continue;try{
    var x=JSON.parse(lines[i]);
    if(x&&x.removed===true&&book(x.book)){
     var kept=[];
     lookup={};
     for(var j=0;j<entries.length;j++){
      var row=entries[j];
      if(row.book===x.book)continue;
      lookup['$'+row.book+'_'+row.ch]=kept.length;
      kept.push(row);
     }
     entries=kept;
     continue;
    }
    if(!x||!book(x.book)||!int(x.ch,0,1000000)||typeof x.uri!=='string'||x.uri.indexOf(base+'qr_')!==0)continue;
    var key='$'+x.book+'_'+x.ch;if(lookup[key]!==undefined)entries[lookup[key]]=x;else if(entries.length<maxCh){lookup[key]=entries.length;entries.push(x);}
   }catch(e){}}
   var size=bytes(s),current=part++;
   // New writers only advance after padding/sealing the current segment.
   if(size>=TEXT_LIMIT){setTimeout(next,20);return;}
   cb(entries,found,segment(current),null,size,current);
  },function(e){
   // 301 is documented missing file; old device/mocks may omit a code.
   if(e.code===301||e.code===-1||e.code===1)cb(entries,found,segment(part),null,0,part);
   else cb(entries,found,segment(part),e,0);
  });
 }
 next();
}
var queryCache=null,cacheUri=null,cacheSize=0,cachePage=0;
function invalidate(){queryCache=null;cacheUri=null;}
function prepare(meta,cb,plan){
 function target(dir){
  var old=dir.old['$'+meta.ch]||null;
  if(!old&&dir.count>=maxCh){cb(null,fault('catalog_limit',-3));return;}
  cb({old:old,u:segment(dir.page),size:dir.size,dir:plan?dir:null});
 }
 if(plan&&plan.directory){target(plan.directory);return;}
 var done=false,t=setTimeout(function(){finish(fault('catalog_prepare_timeout',-2));},3800);
 function finish(e){
  if(done)return false;
  done=true;safeClear(t);invalidate();
  if(e)cb(null,e);
  return !e;
 }
 function take(a,f,u,e,size,page){
  if(!finish(e))return;
  var dir={old:{},count:a.length,page:page,size:size};
  for(var i=0;i<a.length;i++){
   var x=a[i];
   if(x.book===meta.book&&(plan?plan.chs.indexOf(x.ch)>=0:x.ch===meta.ch))
    dir.old['$'+x.ch]={uri:x.uri,n:x.n};
  }
  if(plan)plan.directory=dir;
  target(dir);
 }
 if(queryCache!==null&&cacheUri){take(queryCache,true,cacheUri,null,cacheSize,cachePage);return;}
 list(take);
}
// The batch owns this cursor. Advance only after the exact new row is read back.
function advanceCatalog(index,length,ch){
 var dir=index.dir;
 if(!dir)return;
 if(!index.old)dir.count++;
 delete dir.old['$'+ch];
 dir.size=index.size+length;
 if(dir.size>=TEXT_LIMIT){dir.page++;dir.size=0;}
}

function coverTextUri(id,h){return base+'qr_cover_'+id+'_'+h+'.txt';}
function saveCover(id,h,text,cb){
 var uri=coverTextUri(id,h);
 boundedWrite(uri,text,false,'cover_write',function(){
  setTimeout(function(){
   boundedRead(uri,'cover_read',function(value){
    if(value!==text){cb(false);return;}
    setTimeout(function(){set('qr_art_'+id,'r'+h,cb);},20);
   },function(){cb(false);});
  },20);
 },function(){cb(false);});
}
function get(key, callback, fallback){
 var value=fallback||'';
 var timer=setTimeout(function(){finish(value,false);},1000);
 function finish(result,ok){
  if(timer===null)return;
  clearTimeout(timer);timer=null;
  callback(result,ok);
 }
 try{
  storage.get({key:key,default:value,
   success:function(result){finish(typeof result==='string'?result:value,true);},
   fail:function(){finish(value,false);}
  });
 }catch(e){finish(value,false);}
}
function set(key,value,callback){
 var timer=callback?setTimeout(function(){finish(false);},1000):null;
 function finish(ok){
  if(timer===null)return;
  clearTimeout(timer);timer=null;callback(ok);
 }
 try{
  storage.set({key:key,value:value,success:function(){finish(true);},fail:function(){finish(false);}});
 }catch(e){finish(false);}
}
function check(s){var n=17;for(var i=0;i<s.length;i++)n=(n*31+Number(s.charAt(i)))%97;return n<10?'0'+n:String(n);}
function marks(callback){
 get('qr_marks_v1',function(value,readOk){
  var saved;
  try{saved=JSON.parse(value||'[]');}catch(e){readOk=false;}
  var items=[];
  if(Array.isArray(saved)){
   for(var i=0;i<saved.length&&items.length<10;i++)merge(items,saved[i]);
  }else readOk=false;
  get('wr_bookmarks_v1',function(legacy){
   for(var i=0;i+12<=legacy.length&&items.length<10;i+=12){
    var record=legacy.slice(i,i+12);
    var ch=Number(record.slice(0,3))-300,page=Number(record.slice(10))-1;
    if(check(record.slice(0,8))===record.slice(8,10)&&int(ch,0,49)&&int(page,0,99))
     merge(items,{book:'builtin',ch:ch,p:page});
   }
   callback(items,readOk);
  });
 },'[]');
}
function validMark(x){return x&&(x.book==='builtin'||book(x.book))&&int(x.ch,0,x.book==='builtin'?49:1000000)&&int(x.p,0,10000);}
function merge(a,x){if(!validMark(x))return;for(var i=0;i<a.length;i++)if(a[i].book===x.book&&a[i].ch===x.ch&&a[i].p===x.p&&(a[i].v===3)===(x.v===3))return;if(a.length<10)a.push({book:x.book,ch:x.ch,p:x.p,v:x.v===3?3:2});}
function mergeMarks(incoming,callback){
 marks(function(items,readOk){
  var count=items.length;
  // An empty merge has nothing to persist, even on a freshly installed watch.
  if(!incoming.length){callback(true,count);return;}
  // An unavailable read cannot be used as the base for replacing saved bookmarks.
  if(!readOk){callback(false,count);return;}
  for(var i=0;i<incoming.length;i++)merge(items,incoming[i]);
  if(items.length===count){callback(true,count);return;}
  set('qr_marks_v1',JSON.stringify(items),function(ok){callback(ok,items.length);});
 });
}
function checked(x,cb){chapterScan(x,function(){cb(true);},function(e){cb(false,e&&e.code!==-3&&e.code!==301&&e.code!==1?e:null);});}
function have(m,cb,metadata){
 if(metadata&&queryCache!==null){cb(metadataMatch(queryCache,m));return;}
 var done=false,t=setTimeout(function(){end(false,fault('have_timeout',-2));},3800);
 function end(v,e){if(done)return;done=true;safeClear(t);cb(v,e);}
 try{list(function(a,found,u,err,size,page){if(done)return;if(err){end(false,err);return;}
  if(metadata){cache(a,u,size,page);end(metadataMatch(a,m));return;}
  for(var i=0;i<a.length;i++){var x=a[i];if(x.book===m.book&&x.ch===m.ch&&x.h===m.h&&x.bytes===m.bytes&&(m.ct===undefined||m.ct===x.ct)){checked(x,end);return;}}end(false);
 });}catch(e){end(false,fault('have_exception',-4));}
}
function receipt(id,cb){list(function(a,found,u,err){if(err){cb(null);return;}for(var i=0;i<a.length;i++)if(a[i].id===id){var x=a[i];checked(x,function(ok){cb(ok?{t:'r_done',id:id,book:x.book,ch:x.ch,bytes:x.bytes,h:x.h}:null);});return;}cb(null);});}
// Catalog rows are appended ONLY after full body write/readback. Initial sync
// trusts those durable records; actual recovery of an active write still uses have().
function metadataMatch(a,m){
 for(var i=0;i<a.length;i++){var x=a[i];if(x.book===m.book&&x.ch===m.ch)return x.h===m.h&&x.bytes===m.bytes&&int(x.chars,1,12000)&&int(x.n||1,1,256)&&(m.ct===undefined||m.ct===x.ct);}return false;
}
function cache(a,u,size,page){if(a.length>32){invalidate();return;}queryCache=a;cacheUri=u;cacheSize=size;cachePage=page;}
function status(cb){list(function(a,f,u,e,size,page){if(!e)cache(a,u,size,page);else invalidate();var sum=0;for(var i=0;i<a.length;i++)if(int(a[i].bytes,1,36000))sum+=a[i].bytes;cb(sum);});}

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
 prepare(st.meta,function(x,e){if(st.closed)return;if(!x){cb(false,e);return;}st.index=x;cb(true);},plan);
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
 st.publishing=true;invalidate();st.phase='catalog_write';if(progress)progress(2,st.phase);
 function verify(err){
  if(st.closed)return;if(progress)progress(3,'catalog_verify_schedule');
  defer(st,'catalog_verify_schedule',function(){
   st.phase='catalog_verify';if(progress)progress(4,st.phase);
   boundedRead(index.u,st.phase,function(text){
    if(st.closed)return;if(text.indexOf(line)<0){cb(false,err||fault('catalog_verify',-3));return;}
    advanceCatalog(index,bytes(line),meta.ch);st.index=null;st.closed=true;st.phase='catalog_ok';if(index.old&&index.old.uri!==uri)eraseChapter(index.old);cb(true);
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
export default {saveCover:saveCover,have:have,receipt:receipt,status:status,hash:hash,bytes:bytes,int:int,book:book,get:get,set:set,marks:marks,mergeMarks:mergeMarks,validMark:validMark,stage:stage,push:push,discard:discard,finishStage:finishStage,prepareStage:prepareStage,resume:resume};
