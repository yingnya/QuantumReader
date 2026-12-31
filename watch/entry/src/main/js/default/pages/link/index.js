// Protocol compatibility based on HuaSideload (AGPL-3.0), commit 5c85523f8079c710295bce79bc31d24c619067e5.
// This peer identifier is the dedicated demo's own package, not an existing third-party app.
import router from '@system.router';
import Protocol from '../../common/ReaderProtocol.js';
import brightness from '@system.brightness';
var PHONE='com.quantstrato.linkdemo';
var FP='CA612C488CBB19EE1601EAFFFE084ED6AC674AF264A861D9101CF1A3A191693E';
var api=null, started=false, sequence=0, pending=0, timer=null;
var reader=null, connecting=false, alive=true;
function screenOn(on){try{if(brightness&&brightness.setKeepScreenOn){brightness.setKeepScreenOn({keepScreenOn:on,fail:function(){}});}}catch(e){}}
function short(v){return String(v===undefined?'':v).slice(0,20);}
var expiry=null;
function bytesLabel(n){
 if(n<1024)return n+' B';
 if(n<1048576)return Math.round(n/102.4)/10+' KiB';
 return Math.round(n/104857.6)/10+' MiB';
}
function duration(seconds){
 if(seconds<60)return seconds+' 秒';
 return Math.floor(seconds/60)+' 分 '+(seconds%60)+' 秒';
}
function titlePart(title,offset){
 var result='',n=0;
 for(var i=0;i<title.length&&n<offset+8;i++,n++){
  var c=title.charAt(i);
  if(title.charCodeAt(i)>=55296&&title.charCodeAt(i)<=56319)c+=title.charAt(++i);
  if(n>=offset)result+=c;
 }
 return result;
}
function online(vm){
 vm.online=true;vm.offline=false;

 if(expiry!==null)clearTimeout(expiry);
 expiry=setTimeout(function(){
  if(!alive)return;
  vm.online=false;vm.offline=true;vm.state='请在手机上连接';vm.benchText='';vm.showBar=false;
 },38000);
}
function result(vm,mode,b,why){
 if(!alive)return;
 vm.idle=false;vm.transmitting=mode==='transfer';vm.completed=!vm.transmitting;vm.successIcon=vm.completed&&!why;vm.errorIcon=vm.completed&&!!why;
 var elapsedMs=b?Math.max(1,Date.now()-b.start):0;
 if(b){
  if(vm.fullTitle!==b.title){vm.fullTitle=b.title;vm.titleOffset=0;}
  vm.titleLine=titlePart(b.title,vm.titleOffset)||'同步数据';
 }
 if(vm.transmitting){
  var received=b.bytes+b.partial;
  var rate=b.rate||received*1000/Math.max(elapsedMs,100);
  vm.batchPercent=b.total?Math.min(99,Math.floor(received*100/b.total)):0;
  vm.showBar=true;vm.percent=vm.batchPercent;vm.state='正在同步 '+vm.batchPercent+'%';
  vm.detail=bytesLabel(Math.round(rate))+'/s';
  vm.benchText=b.total&&received===b.total?'正在确认保存':rate>0?'约剩 '+duration(Math.ceil((b.total-received)/rate)):'预计时间待测';
  return;
 }
 vm.resultTitle=why?'同步失败':'同步完成';
 vm.showBar=false;vm.state=vm.resultTitle;vm.detail=why||'耗时 '+duration(Math.ceil(elapsedMs/1000));vm.benchText=b?'已传 '+b.done+' 章 '+bytesLabel(b.bytes):'请重试';
}

// Keep only one test packet in flight. Free its state before catalog access.
var test=null, testTimer=null;
function endTest(vm,notify){
 var old=test;
 test=null;
 clearTimeout(testTimer);
 if(!old)return;
 screenOn(false);
 vm.showBar=false;
 vm.benchText='';
 vm.state=notify?'测速未完成':'已连接';
 vm.detail='等待同步';
 if(notify)vm.send({t:'bench_cancel',id:old.id},false);
}
function armTest(vm,b){
 clearTimeout(testTimer);
 testTimer=setTimeout(function(){
  if(test!==b)return;
  if(b.up&&b.retry<2){b.retry++;b.retries++;sendTest(vm,b);}
  else endTest(vm,true);
 },b.up?3000:10000);
}
function sendTest(vm,b){
 if(test!==b)return;
 var text=new Array(b.len+1).join(String.fromCharCode(65+b.i%26));
 if(!b.start)b.start=Date.now();
 armTest(vm,b);
 vm.send({t:'bench_data',id:b.id,i:b.i,data:text},false);
}
function benchmark(vm,m){
 var b=test;
 if(m.t==='bench_start'){
  if((reader&&reader.busy())||(m.dir!=='down'&&m.dir!=='up')||
     (m.n!==20&&m.n!==50)||(m.len!==256&&m.len!==512&&m.len!==800)||
     (b&&b.id!==m.id)){vm.send({t:'bench_cancel',id:m.id},false);return;}
  if(b){vm.send({t:'bench_ready',id:b.id},false);return;}
  test=b={id:m.id,up:m.dir==='up',len:m.len,n:m.n,i:0,start:0,retry:0,retries:0};
  screenOn(true);
  vm.state=b.up?'上行测速':'下行测速';vm.showBar=true;vm.percent=0;vm.detail='点击下方取消';
  vm.benchText='取消测速';
  armTest(vm,b);
  vm.send({t:'bench_ready',id:b.id},false,function(ok){
   if(test!==b)return;
   if(!ok)endTest(vm,true);
   else if(b.up)sendTest(vm,b);
  });
  return;
 }
 if(!b||b.id!==m.id)return;
 if(m.t==='bench_cancel'){endTest(vm,false);return;}
 if(b.up&&m.t==='bench_ack'&&m.i===b.i){
  b.retry=0;b.i++;
  if(b.i===b.n){
   var durationMs=Math.max(1,Date.now()-b.start);
   endTest(vm,false);
   vm.send({t:'bench_done',id:b.id,bytes:b.n*b.len,ms:durationMs,retries:b.retries,errors:0},false);
   return;
  }
  sendTest(vm,b);
 }else if(!b.up&&m.t==='bench_data'){
  if(m.i<0||m.i%1!==0||m.i>b.i||m.i>=b.n||typeof m.data!=='string'||m.data.length!==b.len)return;
  for(var k=0;k<b.len;k++)if(m.data.charCodeAt(k)!==65+m.i%26)return;
  if(m.i===b.i)b.i++;
  armTest(vm,b);
  vm.send({t:'bench_ack',id:b.id,i:m.i},false);
 }else if(!b.up&&m.t==='bench_done'){
  endTest(vm,b.i!==b.n||m.bytes!==b.len*b.n);return;
 }
 vm.percent=Math.floor(100*b.i/b.n);
}
export default {
 data:{
   idle:true,transmitting:false,completed:false,online:false,offline:true,successIcon:false,errorIcon:false,
   fullTitle:'',titleLine:'',titleOffset:0,batchPercent:0,
   resultTitle:'',
   showBar:true,percent:12,state:'正在连接',detail:'准备通信接口',benchText:''},
 onInit:function(){var self=this;alive=true;reader=Protocol.create(function(m){self.send(m,false);},function(s, percent){
     if (!alive) return;
     if(!self.transmitting){self.state=s;self.showBar=typeof percent==='number';self.percent=self.showBar?percent:0;}
   },screenOn,function(mode,b,why){result(self,mode,b,why);});setTimeout(function(){if(alive)self.connect();},500);},
 connect:function(){
   var self=this;
   if(started||connecting){return;}connecting=true;
   this.state='检测通信接口';this.showBar=true;this.percent=22;
   var we=null,version=0;
   try{if(typeof requireModule==='function'){we=requireModule('@system.wearengine');}}catch(e){}
   try{if(we&&we.getWearEngineVersion){we.getWearEngineVersion({sdkVersion:'3',complete:function(t){var a=String(t||'').split('.');version=parseInt(a[a.length-1],10)||0;}});}}catch(e){}
   setTimeout(function(){
     if(!alive)return;self.percent=56;self.detail='模块 '+(we?'WE':'FA')+' '+version;
     try{if(we&&we.setPackageName){we.setPackageName({appName:PHONE,complete:function(){},fail:function(d,c){self.detail='包名错误 '+short(c);}});we.setFingerprint({appName:PHONE,appCert:FP,complete:function(){},fail:function(d,c){self.detail='指纹错误 '+short(c);}});}}catch(e){self.detail='配置异常';}
     setTimeout(function(){
       if(!alive)return;connecting=false;self.showBar=false;api=version>=401&&we?we:(typeof FeatureAbility!=='undefined'?FeatureAbility:we);
       if(!api||!api.subscribeMsg||!api.sendMsg){self.state='接口不可用';self.detail='无 send/subscribe';return;}
       try{
         api.subscribeMsg({
           success:function(v){self.receive(v);},
           fail:function(d,c){started=false;self.state='订阅失败';self.detail=short(c)+' '+short(d);}
         });
         started=true;self.state='请在手机上连接';self.detail='等手机消息 / Ping';
       }catch(e){started=false;self.state='订阅异常';self.detail=short(e);}
     },100);
   },100);
 },
 receive:function(v){
   if(!v||v.isRegister||v.isFileType){return;}
   var m;
   try{m=JSON.parse(typeof v==='string'?v:v.message);}catch(e){this.detail='非 JSON 消息';return;}
   if(!alive||!m||typeof m.t!=='string'){return;}
   if(test&&m.t.indexOf('r_')===0)endTest(this,false);
   if(m.t==='r_end'){try{reader.receive(m);}catch(e){this.send({t:'r_error',id:m.id,reason:'end_dispatch'},false);}return;}
   if(m.t==='ping'||(m.t==='pong'&&m.id===pending))try{online(this);}catch(e){}
   if(m.t==='r_sync_req'){try{if(this.completed)this.wait();online(this);}catch(e){}}
   if(m.t.indexOf('r_')===0){try{reader.receive(m);}catch(e){this.send({t:'r_error',id:m.id,reason:'storage:watch_receive:-4'},false);}return;}
   if(m.t.indexOf('bench_')===0){benchmark(this,m);return;}
   if(m.t==='ping'){this.state='等待同步';this.detail='ID '+short(m.id);this.send({t:'pong',id:m.id,from:'Watch',build:'1.0.44-packetfiles'},false);}
   else if(m.t==='pong'&&m.id===pending){if(timer){clearTimeout(timer);timer=null;}pending=0;this.state='双向通信成功';this.detail='Pong 校验通过';}
   else {this.state='收到数据';this.detail=short(m.s||m.t);}
 },
 send:function(m,track,done){
   var self=this;
   if(!started||!api){this.state='先初始化';if(done){done(false);}return;}
   try{api.sendMsg({deviceId:'remote',bundleName:PHONE,abilityName:'',message:JSON.stringify(m),
     success:function(){if(track){self.state='已发送 · 等 Pong';}if(done){done(true);}},
     fail:function(d,c){self.state='发送失败';self.detail=short(c)+' '+short(d);if(track){pending=0;if(timer){clearTimeout(timer);timer=null;}}if(done){done(false);}}}
   );}catch(e){this.state='发送异常';this.detail=short(e);if(done){done(false);}}
 },
 benchCancel:function(){endTest(this,true);},
 ping:function(){
   if(!started){this.connect();return;}
   if(pending||test){return;}
   var self=this;sequence++;pending=sequence;this.state='发送 Ping';
   timer=setTimeout(function(){if(pending){pending=0;self.state='等待超时';self.detail='手机未回 Pong';}},8000);
   this.send({t:'ping',id:sequence,from:'Watch'},true);
 },
 titleNext:function(){
   var next=titlePart(this.fullTitle,this.titleOffset+8);
   this.titleOffset=next?this.titleOffset+8:0;
   this.titleLine=next||titlePart(this.fullTitle,0)||'同步数据';
 },
 wait:function(){this.idle=true;this.transmitting=false;this.completed=false;this.successIcon=false;this.errorIcon=false;this.showBar=false;this.titleLine='';this.benchText='';},
 swipe:function(e){if(e.direction==='right')this.exitApp();},
 exitApp:function(){if(reader&&reader.busy()){this.state='传输中，请等待';return;}router.replace({uri:'pages/settings/index'});},
 onDestroy:function(){alive=false;endTest(this,false);clearTimeout(expiry);connecting=false;if(reader)reader.stop();screenOn(false);if(timer){clearTimeout(timer);timer=null;}pending=0;try{if(api&&api.unsubscribeMsg){api.unsubscribeMsg();}}catch(e){}started=false;}
};
