import Store from './ReaderSyncCore.js';
function create(send, view, screen) {
  var batch = null, last = null, timeout = null, alive = true, syncStart = 0;
  function reply(m) { if (alive) send(m); }
  function safeScreen(on){try{screen(on);}catch(e){}}
  function safeView(mode,b,reason){try{view(mode,b,reason);}catch(e){}}
  function finish(reason) {
    if (!batch) return;
    clearTimeout(timeout);timeout=null;
    safeScreen(false);
    safeView(reason ? 'failed' : 'complete', batch, reason);
    batch = null;
    syncStart = 0;
  }
  function watchdog(){
    if(!batch){timeout=null;return;}
    var left=30000-(Date.now()-batch.lastAt);
    if(left<=0){timeout=null;finish('连接超时');return;}
    timeout=setTimeout(watchdog,left);
  }
  function refresh(){
    if(!batch)return;
    var now=Date.now(),amount=batch.bytes+batch.partial;
    batch.lastAt=now;
    if(timeout===null)timeout=setTimeout(watchdog,30000);
    if(!batch.sampleAt||now-batch.sampleAt>=500||batch.shown!==batch.done||amount===batch.total){
      var dt=now-(batch.sampleAt||now);
      if(dt>0&&amount>batch.sampleBytes)batch.rate=(amount-batch.sampleBytes)*1000/dt;
      batch.sampleAt=now;batch.sampleBytes=amount;batch.shown=batch.done;safeView('transfer',batch,'');
    }
  }
  function error(m, message) {
    reply({t:'r_error',id:m.id,reason:message});
    if (batch && m.batch === batch.id) finish(message);
  }
  function start(m) {
    if (batch) {
      if (batch.id === m.id && batch.ready) reply(batch.ready);
      else if (batch.id !== m.id) error(m, '同步忙');
      return;
    }
    if (!Array.isArray(m.chs) || m.chs.length > 20 || !Store.int(m.bytes,0,720000) ||
        !Store.int(m.art,0,16384) || !Store.int(m.hash,0,4294967295) ||
        typeof m.title !== 'string' || m.title.length > 100 ||
        ((m.chs.length || m.art) && !Store.book(m.book))) { error(m,'元数据无效'); return; }
    for (var i=0;i<m.chs.length;i++) {
      if (!Store.int(m.chs[i],0,1000000) || (i && m.chs[i]<=m.chs[i-1])) { error(m,'章节顺序错误');return; }
    }
    var b = {id:m.id, book:m.book, title:m.title, chs:m.chs, total:m.bytes, start:syncStart||Date.now(),
      done:0, bytes:0, partial:0, expected:null};
    last=null;
    batch=b;
    safeScreen(true);
    refresh();
    var wantArt=m.artFormat==='rgb444'&&m.art===1296;
    if(wantArt)b.art={length:m.art,h:m.hash,offset:0,text:''};
    b.ready={t:'r_batch_ready',id:m.id,needArt:wantArt};
    reply(b.ready);
  }
  function artwork(m) {
    var b=batch,a=b&&b.art;
    if(!a||b.id!==m.batch||b.done!==b.chs.length){
      reply({t:'r_error',id:m.id,reason:'art_inactive'});return;
    }
    if(a.last&&a.last.id===m.id&&a.last.off===m.off){reply(a.last);return;}
    if(a.saving)return;
    function acknowledge(saved){
      if(batch!==b)return;
      a.saving=false;
      a.last={t:'r_art_ack',id:m.id,batch:b.id,off:m.off,saved:saved};
      refresh();
      reply(a.last);
    }
    if(m.off!==a.offset||typeof m.data!=='string'||!m.data.length||m.data.length>512||
       a.offset+m.data.length>a.length){
      reply({t:'r_error',id:m.id,reason:'art_fragment'});return;
    }
    for(var i=0;i<m.data.length;i++){
      if('0123456789abcdef'.indexOf(m.data.charAt(i))<0){a.invalid=true;break;}
    }
    a.text+=m.data;
    a.offset+=m.data.length;
    if(a.offset<a.length){acknowledge(false);return;}
    var text=a.text;a.text='';
    if(a.invalid||Store.hash(text)!==a.h){acknowledge(false);return;}
    a.saving=true;refresh();
    Store.saveCover(b.book,a.h,text,acknowledge);

  }
  function receive(m) {
    if (m.t === 'r_sync_req') {
      if(batch){error(m,'同步忙');return true;}
      syncStart=Date.now();
      Store.get('qr_progress_v1',function(s){
        var p=null;
        try {p=JSON.parse(s);}catch(e){}
        if (!p || p.book==='QRsample01' || !Store.book(p.book) || !Store.int(p.ch,0,1000000) || !Store.int(p.p,0,10000)) p=null;
        reply({t:'r_sync_state',id:m.id,point:p});
      });
    } else if (m.t === 'r_batch') start(m);
    else if (m.t === 'r_art') artwork(m);
    else if (m.t === 'r_abort') {
      if(batch && m.batch===batch.id)finish('同步已中断');
    } else if (m.t === 'r_finish') {
      if (last && last.id===m.id && last.batch===m.batch) {reply(last);return true;}
      if (!batch || (batch.art&&batch.art.saving) || batch.id!==m.batch || batch.done!==batch.chs.length || batch.bytes!==batch.total ||
          batch.done!==m.count || batch.bytes!==m.bytes) { error(m,'保存数量不符'); return true; }
      last={t:'r_finished',id:m.id,batch:m.batch,count:batch.done,bytes:batch.bytes};
      finish('');
      reply(last);
    } else return false;
    return true;
  }
  return {
    receive:receive,
    plan:function(){return batch;},
    mismatch:function(m){
      if(!batch)return 'no_batch';
      if(m.batch!==batch.id)return 'batch_id';
      if(m.book!==batch.book)return 'book';
      if(m.ch!==batch.chs[batch.done])return 'chapter:'+batch.chs[batch.done]+'/'+m.ch;
      return 'bytes';
    },
    expect:function(m){
      if(!batch)return !m.batch;
      if(m.batch!==batch.id||m.book!==batch.book||m.ch!==batch.chs[batch.done]||batch.bytes+m.bytes>batch.total)return false;
      batch.expected={id:m.id,batch:m.batch,book:m.book,ch:m.ch,h:m.h,bytes:m.bytes,ct:m.ct};return true;
    },
    expected:function(m){
      var x=batch&&batch.expected;
      return x&&x.id===m.id&&x.book===m.book&&x.ch===m.ch&&x.h===m.h&&x.bytes===m.bytes&&
        (m.batch===undefined||m.batch===x.batch)&&(m.ct===undefined||m.ct===x.ct)?x:null;
    },
    receiptExpected:function(id){var x=batch&&batch.expected;return x&&x.id===id?x:null;},
    progress:function(m,n){
      if(batch && m.batch===batch.id){batch.partial=n;refresh();}
      else if(!m.batch)safeView('transfer',{title:m.title,start:m.started,total:m.bytes,bytes:0,partial:n,done:0},'');
    },
    commit:function(m){
      var b=batch,x=b&&b.expected;
      if(b&&x&&m.id===x.id&&m.batch===x.batch&&m.book===x.book&&m.ch===x.ch&&m.h===x.h&&m.bytes===x.bytes&&
          x.ch===b.chs[b.done]&&b.bytes+x.bytes<=b.total){
        // Mutate the cursor exactly once, before UI, screen or transport callbacks.
        b.done++;b.bytes+=x.bytes;b.partial=0;b.expected=null;return true;
      }
      if(!m.batch)return true;
      return false;
    },
    afterCommit:function(m){if(!batch)safeView('complete',{title:m.title,start:m.started,bytes:m.bytes,done:1},'');},
    fail:function(reason){
      if(batch)finish(reason);else safeView('failed',null,reason);
    },
    busy:function(){return !!batch;},
    stop:function(){alive=false;clearTimeout(timeout);timeout=null;batch=null;safeScreen(false);}
  };
}
export default {create:create};
