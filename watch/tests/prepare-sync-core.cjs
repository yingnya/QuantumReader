// Generate single-module link source to keep API6 compiler heap below limit.
// ReaderStorageCore.js and ReaderWriter.js are canonical; regenerate after changes.
const fs=require('fs'),path=require('path'),d=path.resolve(__dirname,'../entry/src/main/js/default/common');
let core=fs.readFileSync(path.join(d,'ReaderStorageCore.js'),'utf8'),writer=fs.readFileSync(path.join(d,'ReaderWriter.js'),'utf8');
// Link only needs incremental verification; omit the UI's whole-body materialization.
core=core.replace('function chapterScan(x,collect,ok,fail){','function chapterScan(x,ok,fail){').replace('var parts=collect?[]:null,i=0,total=0,chars=0,h=0;','var i=0,total=0,chars=0,h=0;').replace("ok(collect?parts.join(''):'');","ok();").replace('if(collect)parts.push(t);','').replace('function chapterRead(x,ok,fail){chapterScan(x,true,ok,fail);}','').replace('chapterScan(x,false,','chapterScan(x,').replace('chapterRead:chapterRead,','').replace("function coverUri(id,h){return base+'qr_cover_'+id+'_'+h+'.png';}",'').replace('coverUri:coverUri,coverTextUri:coverTextUri,','').replace('read:read,list:list,','').replace('fault:fault,partUri:partUri,erase:erase,eraseChapter:eraseChapter,boundedRead:boundedRead,boundedWrite:boundedWrite,safeClear:safeClear,invalidate:invalidate,prepare:prepare,advanceCatalog:advanceCatalog,','');
const at=core.lastIndexOf('export default '),end=core.lastIndexOf('};');
const wstart=writer.indexOf('var writeSerial=0;'),wend=writer.lastIndexOf('export default ');
let w=writer.slice(wstart,wend).replace(/Core\.(invalidate|prepare|advanceCatalog)\(/g,'$1(');
let out=core.slice(0,at)+ '\n'+w+core.slice(at,end)+',stage:stage,push:push,discard:discard,finishStage:finishStage,prepareStage:prepareStage,resume:resume};\n';
fs.writeFileSync(path.join(d,'ReaderSyncCore.js'),out);
