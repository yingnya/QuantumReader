// UI-only compilation flattening. Canonical storage and sync modules are unchanged.
const fs=require('fs'),path=require('path'),d=path.resolve(__dirname,'../entry/src/main/js/default/common');
let view=fs.readFileSync(path.join(d,'ReaderStorageCore.js'),'utf8');
function omit(a,b){let x=view.indexOf(a),y=view.indexOf(b,x);if(x<0||y<0)throw Error(a);view=view.slice(0,x)+view.slice(y);}
omit('var queryCache=','function coverUri(');
omit('function saveCover(','function get(');
omit('function erase(uri)','// Legacy oversized catalog');
omit('function checked(','export default ');
// Index retains catalogRead and reading/storage helpers. Detail route imports canonical ReaderStore/StorageCore with all deletion helpers.
let v=view.slice(0,view.lastIndexOf('export default '));
let ui=fs.readFileSync(path.join(d,'ReaderStore.js'),'utf8').replace(/^import .*;\n/gm,'').replace('var get=Core.get,coverUri=Core.coverUri;','').replace(/Core\.(\w+)\(/g,'$1(');
ui=ui.slice(0,ui.indexOf('function clearBookState('));
let reading=fs.readFileSync(path.join(d,'Reading.js'),'utf8').replace(/^import .*;\n/gm,'').replace(/Store\.(\w+)\(/g,'$1(');
reading=reading.slice(0,reading.indexOf('function summary('));
if(!v.includes('readArrayBuffer')||!v.includes('function boundedWrite')||!ui.includes('function openChapter'))throw Error('UI/legacy support lost');
fs.writeFileSync(path.join(d,'ReaderViewBundle.js'),v+ui+reading+'\nexport default {chapterRead:chapterRead,hash:hash,bytes:bytes,int:int,book:book,list:list,get:get,set:set,marks:marks,mergeMarks:mergeMarks,stored:stored,cover:cover,mapPage:mapPage,glyphs:glyphs,rows:rows,shelf:shelf,openChapter:openChapter,preferences:preferences,savePreferences:savePreferences,history:history,record:record};\n');
