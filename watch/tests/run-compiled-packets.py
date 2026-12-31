#!/usr/bin/env python3
"""Official SDK 48KiB actual controller; independent file events and exact
synthetic 39-message user log. Native mock denies reentrant read/write."""
import json,pathlib,subprocess,sys,tempfile
sdk,build=map(pathlib.Path,sys.argv[1:3]);one='--one' in sys.argv[3:];here=pathlib.Path(__file__).resolve().parent
rows=[json.loads(s) for s in (here/'exact-9947-39.jsonl').read_text().splitlines()]
meta,*data,end=rows
assert len(data)==39 and meta['bytes']==9947 and meta['chars']==3450 and meta['h']==143832721 and len(data[-1]['s'].encode())==248 and data[-1]['h']==2884055039
def h(s):
 b=s.encode('utf-16-le');a=0
 for i in range(0,len(b),2):a=(a*31+int.from_bytes(b[i:i+2],'little'))&0xffffffff
 return a
with tempfile.TemporaryDirectory() as td:
 p=pathlib.Path(td);bc=p/'bridge.bc'
 subprocess.run([str(sdk/'jerry-snapshot'),'generate','-o',str(bc),str(here/'compiled-packet-bridge.js')],check=True)
 scripts=[]
 def add(code):
  f=p/f'{len(scripts):02}.js';f.write_text(code);scripts.append(str(f))
 def msg(m,condition):
  wire=json.dumps(m,ensure_ascii=False,separators=(',',':'))
  add('listener({message:'+json.dumps(wire,ensure_ascii=False)+'});drainIO();if(!('+condition+'))throw Error("response");if(typeof gc==="function")gc();')
 add('page.onInit();tick(500);tick(100);tick(100);')
 book=meta['book'];batch=meta['batch']
 msg(dict(t='r_status_req',id=1),"last.t==='r_status'&&last.stage==='build_1_0_44_packetfiles'&&last.usedBytes===1104")
 add('for(var i=0;i<3;i++){listener({message:JSON.stringify({t:"r_have_req",id:10+i,book:"Book1234",ch:i,h:668143000,bytes:368,ct:"Old"+i})});drainIO();if(last.t!=="r_have"||!last.committed)throw Error("old have");if(typeof gc==="function")gc();}')
 msg(dict(t='r_have_req',id=13,book=book,ch=3,h=meta['h'],bytes=9947,ct=meta['ct']),"last.t==='r_have'&&!last.committed")
 small='第二章测试1234567890';smallBytes=len(small.encode());smallH=h(small);smallId=100002
 msg(dict(t='r_batch',id=batch,book=book,chs=([3] if one else [3,4]),bytes=9947+(0 if one else smallBytes),title='Synthetic',art=0,hash=0),"last.t==='r_batch_ready'")
 msg(meta,"last.t==='r_ready'")
 i=0
 while i<len(data):
  j=i+1
  while j<len(data) and data[j]['s']==data[i]['s']:j+=1
  if j-i>=3:
   m=dict(data[i],i=0);wire=json.dumps(m,ensure_ascii=False,separators=(',',':'));prefix,suffix=wire.split('"i":0',1);prefix+='"i":'
   add('var p='+json.dumps(prefix,ensure_ascii=False)+',q='+json.dumps(suffix,ensure_ascii=False)+';for(var k='+str(i)+';k<'+str(j)+';k++){listener({message:p+k+q});drainIO();if(last.t!=="r_ack"||last.i!==k)throw Error("packet");if(typeof gc==="function")gc();}p=q="";')
  else:
   for k in range(i,j):msg(data[k],f"last.t==='r_ack'&&last.i==={k}")
  i=j
 add("if(writes!==39||stored!==3450||totalH!==143832721||catalog!=='')throw Error('staged packet verification');")
 msg(end,"last.t==='r_done'&&writes===39&&catalog.indexOf('143832721')>=0&&stages===30")
 add("var beforeR=reads,beforeW=writes;")
 msg(end,"last.t==='r_done'&&reads===beforeR&&writes===beforeW")
 if not one:
  msg(dict(t='r_start',id=smallId,batch=batch,book=book,title='Synthetic',ch=4,ct='Chapter4',parts=1,chars=len(small),bytes=smallBytes,h=smallH,count=len(small)),"last.t==='r_ready'")
  msg(dict(t='r_data',id=smallId,i=0,s=small,h=smallH),"last.t==='r_ack'&&last.i===0")
  msg(dict(t='r_end',id=smallId),"last.t==='r_done'&&writes===40&&catalog.indexOf('143832721')>=0")
 msg(dict(t='r_finish',id=100019,batch=batch,count=1 if one else 2,bytes=9947+(0 if one else smallBytes)),f"last.t==='r_finished'&&last.count==={1 if one else 2}")
 add("print('SDK actual legacy 3 + exact 39 packet 9947B/3450/h143832721; independent I/O, duplicate end PASS');")
 subprocess.run([str(sdk/'jerry'),'--mem-stats','--exec-snapshot',str(bc),'--exec-snapshot',str(build/'pages/link/index.bc'),*scripts],check=True)
