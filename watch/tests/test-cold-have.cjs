const fs=require('fs'),path=require('path'),assert=require('assert');
const root=path.resolve(process.argv[2]||path.join(__dirname,'..'),'entry/src/main/js/default');
const files={},kv={},timers=new Map(),messages=[],modules={}; let serial=0,now=0,mode='',reads=0;
function timer(fn,ms){timers.set(++serial,{fn,at:now+ms});return serial}
function advance(ms){const end=now+ms;while(true){let sel;for(const x of timers)if(x[1].at<=end&&(!sel||x[1].at<sel[1].at))sel=x;if(!sel)break;timers.delete(sel[0]);now=sel[1].at;sel[1].fn();}now=end;}
modules['@system.file']={
 readText(o){reads++;if(mode==='noCatalog'&&o.uri.includes('qr_catalog'))return;if(mode==='noChapter'&&!o.uri.includes('qr_catalog'))return;
 if(mode==='throwChapter'&&!o.uri.includes('qr_catalog'))throw Error('native read exception');
 if(mode==='slowBoth'){timer(()=>{if(!(o.uri in files))o.fail('',301);else o.success({text:files[o.uri]});},2600);return;}
 if(!(o.uri in files))o.fail('',301);else o.success({text:files[o.uri]});},
 readArrayBuffer(o){if(!(o.uri in files))return o.fail('',301);o.success({buffer:Buffer.from(files[o.uri]).subarray(o.position||0,(o.position||0)+(o.length||4096))});},
 writeText(o){files[o.uri]=(o.append?files[o.uri]||'':'')+o.text;o.success();},delete(o){delete files[o.uri];o.success();}};
modules['@system.storage']={get(o){o.success(kv[o.key]||'');},set(o){kv[o.key]=o.value;o.success();}};
function load(f){if(modules[f])return modules[f];const deps={};const s=fs.readFileSync(path.join(root,f),'utf8').replace(/^import (\w+) from '([^']+)';/gm,(_,n,k)=>{deps[n]=load(k.startsWith('@')?k:path.posix.join(path.posix.dirname(f),k));return 'var '+n+'=deps.'+n+';';});return modules[f]=Function('deps','setTimeout','clearTimeout',s.replace('export default ','return '))(deps,timer,i=>timers.delete(i));}
const S=load('common/ReaderSyncCore.js'),P=load('common/ReaderProtocol.js').create(m=>messages.push(m),()=>{},()=>{});
const book='0123456789abcdef01234567',prefix='x'.repeat(361),target=668143000;
let base=(BigInt(S.hash(prefix))*31n**7n+32n*(31n**7n-1n)/30n)%4294967296n;
let value=(BigInt(target)-base+4294967296n)%4294967296n,arr=[];
for(let i=0;i<7;i++){arr.unshift(String.fromCharCode(32+Number(value%31n)));value/=31n;}
const body=prefix+arr.join('');assert.equal(S.bytes(body),368);assert.equal(S.hash(body),target);
const rows=[];
for(let i=0;i<3;i++){let text=i===0?body:'旧章'+i+'😀',uri='internal://app/qr_'+book+'_'+i+'_10000'+i+'_12345678';files[uri]=text;rows.push({id:100000+i,book,title:'书名',ch:i,ct:'第'+i+'章',uri,h:S.hash(text),bytes:S.bytes(text),chars:text.length,count:Array.from(text).length});}
files['internal://app/qr_catalog_v1']=rows.map(x=>JSON.stringify(x)).join('\n')+'\n';
let id=101;function ask(opts,modeName,allowed){mode=modeName;messages.length=0;const m=Object.assign({t:'r_have_req',id:++id,book,ch:0,bytes:368,h:target,ct:'第0章'},opts);P.receive(m);advance(4500);assert.equal(messages.length,1,'bounded response '+modeName+' '+JSON.stringify(messages));let r=messages[0];assert.equal(r.id,m.id);assert(allowed(r),JSON.stringify(r));advance(10000);assert.equal(messages.length,1,'duplicate late response');console.log('PASS '+modeName+' '+JSON.stringify(r));}
// First connection loads catalog at status; the exact failed firmware request now
// replies with no native operations even when every file read would hang.
P.receive({t:'r_status_req',id:1});assert.equal(messages.at(-1).t,'r_status');
let baseline=reads;
ask({},'noCatalog',r=>r.t==='r_have'&&r.committed===true);
ask({},'noChapter',r=>r.t==='r_have'&&r.committed===true);
ask({h:target+1},'wrongHash',r=>r.t==='r_have'&&!r.committed);
ask({ct:'different'},'wrongTitle',r=>r.t==='r_have'&&!r.committed);
ask({ch:8},'missing',r=>r.t==='r_have'&&!r.committed);
assert.equal(reads,baseline,'hot preflight must not call native file API');
// Active write recovery still goes through actual verified body, bounded by deadline.
for(const m of ['noCatalog','noChapter','slowBoth','throwChapter']){
 mode=m;let result;S.have({book,ch:0,bytes:368,h:target,ct:'第0章'},(ok,e)=>result={ok,e});advance(4500);assert(result&&!result.ok&&result.e);advance(10000);
}
assert.equal(files['internal://app/qr_catalog_v1'],rows.map(x=>JSON.stringify(x)).join('\n')+'\n');
// Fresh empty catalog from a new status clears prior metadata.
delete files['internal://app/qr_catalog_v1'];mode='normal';P.receive({t:'r_status_req',id:99});baseline=reads;
ask({},'noCatalog',r=>r.t==='r_have'&&!r.committed);
assert.equal(reads,baseline);
console.log('PASS exact legacy/fresh catalog preflight, no I/O; active recovery bounded and verified');
