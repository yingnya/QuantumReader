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
function chapterScan(x,collect,ok,fail){
 var n=x.n===undefined?1:x.n;
 if(!int(n,1,256)){fail(fault('chapter_parts',-3));return;}
 var parts=collect?[]:null,i=0,total=0,chars=0,h=0;
 function next(){
  if(i===n){if(chars!==x.chars||total!==x.bytes||h!==x.h){fail(fault('chapter_verify',-3));return;}ok(collect?parts.join(''):'');return;}
  boundedRead(partUri(x.uri,i,n),'chapter_read_'+i,function(t){
   var b=bytes(t);if(b<1||(n>1&&b>TEXT_LIMIT)||total+b>x.bytes){fail(fault('chapter_part_'+i,-3));return;}
   if(collect)parts.push(t);h=hash(t,h);chars+=t.length;total+=b;i++;if(i===n)next();else setTimeout(next,20);
  },fail);
 }
 next();
}
function chapterRead(x,ok,fail){chapterScan(x,true,ok,fail);}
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
function coverUri(id,h){return base+'qr_cover_'+id+'_'+h+'.png';}
function coverTextUri(id,h){return base+'qr_cover_'+id+'_'+h+'.txt';}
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

// Check the file metadata only on explicit long press. Avoid reading every chapter into RAM.
function stored(catalog,id,progress,cb){
 // The committed catalog already contains the phone-supplied chapter metadata.
 // Metadata lookup is optional on Lite devices and may never call back.
 var entries=catalog.filter(function(x){return x.book===id;});
 cb(entries);
}
function cover(id,cb){
 var fallback='common/ui/cover.png';
 get('qr_art_'+id,function(h){
  var thumbnail=h.charAt(0)==='r';if(thumbnail)h=h.slice(1);
  var valid=typeof h==='string'&&h.length>=1&&h.length<=10;for(var i=0;valid&&i<h.length;i++){var d=h.charCodeAt(i);if(d<48||d>57)valid=false;}if(!valid){cb(fallback);return;}
  if(thumbnail){
   setTimeout(function(){
    boundedRead(coverTextUri(id,h),'cover_read',function(text){
     if(text.length===1296&&String(hash(text))===h)cb('',text);else cb(fallback);
    },function(){cb(fallback);});
   },20);
   return;
  }
  var uri=coverUri(id,h),done=false;
  var timer=setTimeout(function(){finish(fallback);},800);
  function finish(value){if(done)return;done=true;clearTimeout(timer);cb(value);}
  if(!file.get){finish(fallback);return;}
  try{file.get({uri:uri,success:function(){finish(uri);},fail:function(){finish(fallback);}});}
  catch(e){finish(fallback);}
 });
}
// Estimated advances in hundredths of a CJK em. Let the native text renderer
// kern each run. The outer rows have less space on a round screen.
function advance(c){
 var code=c.charCodeAt(0);
 if(code>=768&&code<=879||code===8205||code===65039)return 0;
 if(code>=127)return c.length===2?120:100;
 if(" ilI.,:;!'|".indexOf(c)>=0)return 36;
 if("mwMW@%&".indexOf(c)>=0)return 98;
 if(code>=65&&code<=90)return 77;
 return 62;
}
function rows(s,legacyWidth){
 var out=[],lines=s.split('\r\n').join('\n').split('\r').join('\n').split('\n');
 for(var i=0;i<lines.length;i++){
  var line=lines[i],run='',width=0;
  if(!line.length){out.push('　');continue;}
  for(var j=0;j<line.length;j++){
   var c=line.charAt(j),code=line.charCodeAt(j);
   if(code>=55296&&code<=56319&&j+1<line.length)c+=line.charAt(++j);
   var row=out.length%6;
   var limit=legacyWidth||(row===0||row===5?900:1000);
   var size=legacyWidth?1:advance(c);
   if(run&&width+size>limit){out.push(run);run='';width=0;}
   run+=c;
   width+=size;
  }
  if(run)out.push(run);
 }
 return out;
}
function mapPage(text,lines,page,version){
 if(!page||version===3)return page;
 var old=rows(text,version===2?8:9),offset=0,n=0,i=0;
 for(i=0;i<Math.min(old.length,page*6);i++)offset+=old[i].length;
 for(i=0;i<lines.length-1&&n+lines[i].length<=offset;i++)n+=lines[i].length;
 return Math.floor(i/6);
}
// Complete storage operations before Android's five-second request deadline.
function glyphs(s){var a=[];for(var i=0;i<s.length;i++){var c=s.charAt(i),n=s.charCodeAt(i);if(n>=55296&&n<=56319&&i+1<s.length)c+=s.charAt(++i);a.push(c);}return a;}
// The sample is virtual so it never consumes a slot in the transfer catalog.
var demo='QRsample01';
var sample=[
 '清晨的第一班车开过河桥，车窗映着一小片淡蓝的天。小予抬起手腕，接着读昨天没读完的故事。\n\n轻点屏幕左右两侧可以翻页。长按正文，试着给这一页加个书签。',
 '午后，河堤上的树影落进水里。她在长椅上坐了一会儿，听见骑车人清脆的铃声。\n\n打开设置中的自动翻页，阅读时就可以在菜单里暂停或继续。',
 '夜里，车站的灯一盏盏亮了起来。小予把故事读到最后一行，窗外正好升起月亮。\n\n这本示例书可以在书架上长按封面进入详情，确认后删除。'
];
function shelf(callback){
 list(function(entries,found,uri,error){
  if(error){callback(null);return;}
  setTimeout(function(){
   get('qr_sample_removed',function(removed){
    if(removed!=='yes'){
     var names=['河桥','午后','归途'];
     for(var i=0;i<sample.length;i++){
      var text=sample[i];
      entries.push({book:demo,ch:i,title:'腕上时光',ct:names[i],chars:text.length,
        bytes:bytes(text),h:hash(text),sample:true});
     }
    }
    callback(entries);
   });
  },20);
 });
}
function openChapter(x,ok,fail){
 if(x.sample){ok(sample[x.ch]);return;}
 chapterRead(x,ok,fail);
}

function parse(value) {
  try {return JSON.parse(value) || {};} catch(e) {return {};}
}
function preferences(callback) {
  get('qr_turn',function(value){
    var prefs=parse(value);
    callback({enabled:prefs.enabled===true,seconds:int(prefs.seconds,3,120)?prefs.seconds:15});
  });
}
function savePreferences(prefs) {
  set('qr_turn',JSON.stringify(prefs));
}
function history(book,cb) {
  get('qr_info_'+book,function(value){
    var info=parse(value);
    if(!info.read)info.read={};
    if(info.point){cb(info);return;}
    get('qr_progress_v1',function(s){
      var old=parse(s);
      if(old.book===book)info.point=old;
      cb(info);
    });
  });
}
function record(info,book,ch,page,pages) {
  var point={book:book,ch:ch,p:page,v:3,pages:pages};
  info.point=point;
  var fraction=page+1===pages?1000:Math.floor(1000*page/pages);
  info.read[ch]=Math.max(fraction,info.read[ch]||0);
  set('qr_progress_v1',JSON.stringify(point));
  set('qr_info_'+book,JSON.stringify(info));
}

export default {chapterRead:chapterRead,hash:hash,bytes:bytes,int:int,book:book,list:list,get:get,set:set,marks:marks,mergeMarks:mergeMarks,stored:stored,cover:cover,mapPage:mapPage,glyphs:glyphs,rows:rows,shelf:shelf,openChapter:openChapter,preferences:preferences,savePreferences:savePreferences,history:history,record:record};
