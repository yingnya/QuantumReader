import Store from './ReaderStore.js';

function parse(value) {
  try {return JSON.parse(value) || {};} catch(e) {return {};}
}
function preferences(callback) {
  Store.get('qr_turn',function(value){
    var prefs=parse(value);
    callback({enabled:prefs.enabled===true,seconds:Store.int(prefs.seconds,3,120)?prefs.seconds:15});
  });
}
function savePreferences(prefs) {
  Store.set('qr_turn',JSON.stringify(prefs));
}
function history(book,cb) {
  Store.get('qr_info_'+book,function(value){
    var info=parse(value);
    if(!info.read)info.read={};
    if(info.point){cb(info);return;}
    Store.get('qr_progress_v1',function(s){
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
  Store.set('qr_progress_v1',JSON.stringify(point));
  Store.set('qr_info_'+book,JSON.stringify(info));
}
function summary(catalog,id,info) {
  var entries=catalog.filter(function(x){return x.book===id;});
  entries.sort(function(x,y){return x.ch-y.ch;});
  var first=0,last=0,ranges=[],count=0,complete=0,read=0;
  function closeRange(){ranges.push(first===last?String(last):first+'–'+last);}
  for(var i=0;i<entries.length;i++){
    var x=entries[i],num=x.ch+1;
    if(!i||num!==last+1){
      if(i)closeRange();
      first=num;
    }
    last=num;
    var chars=x.count||x.chars;
    count+=chars;
    var fraction=info.read[x.ch]||0;
    if(fraction===1000)complete++;
    read+=fraction*chars;
  }
  if(entries.length)closeRange();
  return {total:entries.length, ranges:ranges, chars:count, completed:complete,
    percent:count?Math.floor(read/count/10):0};
}
export default {preferences:preferences,savePreferences:savePreferences,history:history,record:record,summary:summary};
