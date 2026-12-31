import Core from './ReaderStorageCore.js';
import file from '@system.file';
var get=Core.get,coverUri=Core.coverUri;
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
    Core.boundedRead(Core.coverTextUri(id,h),'cover_read',function(text){
     if(text.length===1296&&String(Core.hash(text))===h)cb('',text);else cb(fallback);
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
 Core.list(function(entries,found,uri,error){
  if(error){callback(null);return;}
  setTimeout(function(){
   Core.get('qr_sample_removed',function(removed){
    if(removed!=='yes'){
     var names=['河桥','午后','归途'];
     for(var i=0;i<sample.length;i++){
      var text=sample[i];
      entries.push({book:demo,ch:i,title:'腕上时光',ct:names[i],chars:text.length,
        bytes:Core.bytes(text),h:Core.hash(text),sample:true});
     }
    }
    callback(entries);
   });
  },20);
 });
}
function openChapter(x,ok,fail){
 if(x.sample){ok(sample[x.ch]);return;}
 Core.chapterRead(x,ok,fail);
}
function clearBookState(id,done){
 Core.set('qr_info_'+id,'');
 Core.get('qr_progress_v1',function(s){
  var point;
  try{point=JSON.parse(s);}catch(e){}
  if(point&&point.book===id)Core.set('qr_progress_v1','');
  done(true);
 });
}
function removeBook(id,done,progress){
 if(id===demo){
  Core.set('qr_sample_removed','yes',function(ok){
   if(ok)clearBookState(id,done);else done(false);
  });
  return;
 }
 if(!Core.book(id)){done(false);return;}
 Core.list(function(entries,found,uri,error){
  if(error||!found){done(false);return;}
  var removed=entries.filter(function(x){return x.book===id;});
  if(!removed.length){done(false);return;}
  // Publish the removal before reclaiming files. Never erase after an uncertain write.
  var line='\n'+JSON.stringify({book:id,removed:true,stamp:Date.now()})+'\n';
  function verify(){
   setTimeout(function(){
    Core.boundedRead(uri,'remove_verify',function(text){
     if(text.slice(-line.length)!==line){done(false);return;}
     var i=0,part=0;
     function clean(){
      if(i>=removed.length){
       Core.get('qr_art_'+id,function(h){
        if(h&&h.charAt(0)==='r'&&String(Number(h.slice(1)))===h.slice(1)){
         Core.erase(Core.coverTextUri(id,h.slice(1)));
        }
        Core.set('qr_art_'+id,'');
        clearBookState(id,done);
       });
       return;
      }
      if(part===0&&progress)progress(i,removed.length);
      var row=removed[i];
      if(row.uri.indexOf('internal://app/qr_'+id+'_')===0&&Core.int(row.n||1,1,256)){
       Core.erase(Core.partUri(row.uri,part,row.n||1));
       part++;
      }else part=row.n||1;
      if(part>=(row.n||1)){i++;part=0;}
      setTimeout(clean,20);
     }
     setTimeout(clean,20);
    },function(){done(false);});
   },20);
  }
  setTimeout(function(){Core.boundedWrite(uri,line,true,'remove',verify,verify);},20);
 });
}
var Store={shelf:shelf,openChapter:openChapter,removeBook:removeBook,stored:stored,cover:cover,mapPage:mapPage,glyphs:glyphs,rows:rows};
for(var key in Core)Store[key]=Core[key];
export default Store;
