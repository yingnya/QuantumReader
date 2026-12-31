var page,listener,last,tm={},seq=0,catalog='',temp='',stored=0,writes=0,reads=0,totalH=0,job,kind,busyNative=false,stages=0;
function ViewModel(s){page=s;for(var k in s.data)s[k]=s.data[k];delete s.data;return s;}
function setTimeout(fn,ms){seq++;if(ms<1000)tm[seq]=[fn,ms];return seq;}
function clearTimeout(i){delete tm[i];}
function tick(ms){for(var k in tm){var t=tm[k];if(t&&t[1]===ms){delete tm[k];t[0]();}}}
function oldCatalog(){
 var out='';for(var i=0;i<3;i++)out+='{"id":'+(100000+i)+',"book":"Book1234","ch":'+i+',"title":"Old","ct":"Old'+i+'","uri":"internal://app/qr_legacy_'+i+'","h":668143000,"bytes":368,"chars":368}\n';return out;
}
function drainIO(){
 for(var loops=0;loops<100;loops++){
  if(job){
   var o=job,k=kind;job=null;var isCat=o.uri.indexOf('catalog')>=0;busyNative=true;
   if(k===0){reads++;var v=isCat?oldCatalog()+catalog:temp;if(!isCat)temp='';o.success({text:v});v='';}
   else{if(isCat)catalog+=o.text;else{temp=o.text;writes++;stored+=temp.length;for(var i=0;i<temp.length;i++)totalH=(totalH*31+temp.charCodeAt(i))>>>0;}o.success();}
   busyNative=false;o=null;if(typeof gc==='function')gc();continue;
  }
  var found=false;for(var k in tm){var t=tm[k];if(t&&(t[1]===20||t[1]===50)){delete tm[k];t[0]();t=null;if(typeof gc==='function')gc();found=true;break;}}
  if(!found)return;
 }
 throw Error('unbounded callback chain');
}
function requireNative(n){
 if(n==='system.file')return {readText:function(o){if(busyNative)throw Error('native reentrant read denied');if(job)throw Error('pending IO');job=o;kind=0;},writeText:function(o){if(busyNative)throw Error('native reentrant write denied');if(job)throw Error('pending IO');job=o;kind=1;}};
 return {};
}
var FeatureAbility={subscribeMsg:function(o){listener=o.success;},sendMsg:function(o){last=JSON.parse(o.message);if(last.t==='r_saving')stages|=1<<last.done;o.success();}};
