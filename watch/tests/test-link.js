const fs=require('fs'), vm=require('vm'), assert=require('assert');
const js=fs.readFileSync(__dirname+'/../entry/src/main/js/default/pages/link/index.js','utf8')
.replace("import router from '@system.router';","var router={replace:function(){}};")
.replace("import Protocol from '../../common/ReaderProtocol.js';","var Protocol={create:function(){return {busy:function(){return false},receive:function(){},stop:function(){}}}};")
.replace("import brightness from '@system.brightness';","var brightness={setKeepScreenOn:function(){}};")
.replace('export default {','module.exports={');
function fake(useApi=true) {
  const timers=new Map(), tx=[]; let next=0, subscription, failure, stopped=false;
  const env={module:{exports:{}},JSON, String, parseInt,setTimeout(fn,ms){timers.set(++next,{fn,ms});return next},clearTimeout(id){timers.delete(id)}};
  if(useApi) env.FeatureAbility={
    subscribeMsg(o){subscription=o.success;failure=o.fail},
    sendMsg(o){tx.push(JSON.parse(o.message));o.success()},
    unsubscribeMsg(){stopped=true}
  };
  vm.createContext(env);vm.runInContext(js,env);
  const page=env.module.exports;Object.keys(page.data).forEach(k=>page[k]=page.data[k]);
  function tick(ms){for(const [id,t] of [...timers]) if(t.ms===ms){timers.delete(id);t.fn()}}
  return {page,tx,tick,receive(m){subscription({message:JSON.stringify(m)})},failure(c){failure('failed',c)},stopped:()=>stopped};
}
const t=fake();t.page.connect();t.tick(100);t.tick(100);assert.equal(t.page.state,'请在手机上连接');
t.page.ping();assert.equal(t.tx[0].t,'ping');t.receive({t:'pong',id:t.tx[0].id});assert.equal(t.page.state,'双向通信成功');
t.receive({t:'ping',id:123});assert.equal(t.tx[1].t,'pong');assert.equal(t.tx[1].id,123);t.page.ping();t.tick(8000);assert.equal(t.page.state,'等待超时');
t.failure(206);assert.equal(t.page.state,'订阅失败');t.page.onDestroy();assert(t.stopped());
const u=fake(false);u.page.connect();u.tick(100);u.tick(100);assert.equal(u.page.state,'接口不可用');
console.log('PASS: init, matching Pong, phone Ping echo, timeout, failure code, unsubscribe, missing API');

const b=fake();b.page.connect();b.tick(100);b.tick(100);
b.receive({t:'bench_start',id:123,dir:'down',n:20,len:512});
assert.equal(b.tx[0].t,'bench_ready');
b.receive({t:'bench_data',id:123,i:0,data:'bad'});
assert.equal(b.tx.length,1);
for(let i=0;i<20;i++){
 const m={t:'bench_data',id:123,i,data:String.fromCharCode(65+i).repeat(512)};
 b.receive(m);if(i===1)b.receive(m);
 assert.equal(b.tx.at(-1).t,'bench_ack');assert.equal(b.tx.at(-1).i,i);
}
b.receive({t:'bench_done',id:123,bytes:10240});
b.receive({t:'bench_start',id:124,dir:'up',n:20,len:512});
for(let i=0;i<20;i++){
 if(i===1)b.tick(3000);
 assert.equal(b.tx.at(-1).i,i);assert.equal(b.tx.at(-1).data,String.fromCharCode(65+i).repeat(512));
 b.receive({t:'bench_ack',id:124,i});
}
assert.equal(b.tx.at(-1).t,'bench_done');assert.equal(b.tx.at(-1).retries,1);
b.receive({t:'bench_start',id:125,dir:'down',n:20,len:512});b.tick(10000);
assert.equal(b.tx.at(-1).t,'bench_cancel');
b.receive({t:'ping',id:126});assert.equal(b.tx.at(-1).t,'pong');
console.log('PASS bidirectional 10 KiB, invalid chunk, duplicate, retry, timeout and next ping');
