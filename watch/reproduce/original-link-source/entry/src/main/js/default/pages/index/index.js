import router from '@system.router';
import Reading from '../../common/Reading.js';
import app from '@system.app';
import Store from '../../common/ReaderStore.js';
import battery from '@system.battery';

var catalog = [], books = [], items = [], rows = [];
var mode = 'home', cursor = 0, chapter = null, page = 0, titlePage = 0;
var alive = false, loadSeq = 0, beforeLoad = 'home', timer = null;

var prefs={enabled:false,seconds:15}, turnTimer=null, hidden=false, history=null;
var turnPaused=false;
var systemTimer=null, batteryCounter=0;
function updateSystem(vm){
 if(!alive||hidden)return;
 var now=new Date();
 vm.timeText=('0'+now.getHours()).slice(-2)+':'+('0'+now.getMinutes()).slice(-2);
 if(batteryCounter++%5===0){
  try{battery.getStatus({success:function(data){
   if(alive&&data&&typeof data.level==='number'&&data.level>=0&&data.level<=1)
    vm.batteryText=Math.round(data.level*100)+'%';
  }});}catch(e){}
 }
 systemTimer=setTimeout(function(){updateSystem(vm);},60000);
}
var shelfStart=0, shelfSeq=0, details=null, rangeIndex=0, nameIndex=0;
function digit(vm,value){
  if(mode!=='search'||vm.chapterNumber.length>=7)return;
  vm.chapterNumber+=value;
  vm.searchNote='输入章节编号';
}
function stopTurn(vm){
  clearTimeout(turnTimer);
  turnTimer=null;
  vm.countdown='';
}
function scheduleTurn(vm){
  stopTurn(vm);
  if(!prefs.enabled||turnPaused||mode!=='read'||hidden||!alive)return;
  var end=Date.now()+prefs.seconds*1000;
  function tick(){
    if(mode!=='read'||hidden||!alive)return;
    var left=Math.ceil((end-Date.now())/1000);
    if(left<=0){turnTimer=null;turn(vm,1);return;}
    vm.countdown=left+'s';
    turnTimer=setTimeout(tick,1000);
  }
  tick();
}
var coverPixels=[],detailIndex=0;
function showThumbnail(vm,key,pixels,width,height,valid){
 vm[key+'Pixels']=true;vm[key+'Default']=false;
 setTimeout(function(){
  if(!valid())return;
  try{
   var ref=vm.$refs&&vm.$refs[key];
   var ctx=ref&&ref.getContext('2d');
   if(!ctx)throw 1;
   for(var row=0;row<24;row++){
    var col=0;
    while(col<18){
     var offset=(row*18+col)*3,color=pixels.slice(offset,offset+3),end=col+1;
     while(end<18&&pixels.slice((row*18+end)*3,(row*18+end)*3+3)===color)end++;
     ctx.fillStyle='#'+color.charAt(0)+color.charAt(0)+color.charAt(1)+color.charAt(1)+color.charAt(2)+color.charAt(2);
     ctx.fillRect(Math.floor(col*width/18),Math.floor(row*height/24),
       Math.floor(end*width/18)-Math.floor(col*width/18),Math.floor((row+1)*height/24)-Math.floor(row*height/24));
     col=end;
    }
   }
  }catch(e){vm[key+'Pixels']=false;vm[key+'Default']=true;}
 },30);
}
function loadCovers(vm){
  var seq=++shelfSeq;
  function load(index){
    var item=items[cursor+index];
    var key='cover'+index;
    vm[key]='';vm[key+'Custom']=false;vm[key+'Default']=true;vm[key+'Pixels']=false;
    coverPixels[index]='';
    if(!item){if(index===0)load(1);return;}
    function valid(){return alive&&mode==='books'&&seq===shelfSeq;}
    Store.cover(item.book,function(src,pixels){
      if(!valid())return;
      if(pixels){
        coverPixels[index]=pixels;
        showThumbnail(vm,key,pixels,108,144,valid);
      }else if(src.indexOf('internal://')===0){
        vm[key]=src;vm[key+'Default']=false;vm[key+'Custom']=true;
      }
      if(index===0)setTimeout(function(){if(valid())load(1);},20);
    });
  }
  vm.cover1Custom=false;vm.cover1Pixels=false;vm.cover1Default=true;
  load(0);
}
function detail(vm,index){
  if(mode!=='books'||!items[cursor+index])return;
  detailIndex=index;
  var x=items[cursor+index],seq=begin(vm);
  stage(vm,seq,'统计书籍',30,function(){
    Reading.history(x.book,function(info){
      if(!current(seq))return;
      Store.stored(catalog,x.book,function(i,total){
        if(!current(seq))return false;
        vm.percent=30+Math.floor(i*65/total);
        return true;
      },function(entries){
      if(!current(seq))return;
      if(!entries.length){failed(vm,'未找到章节');return;}
      details=Reading.summary(entries,x.book,info);
      details.title=Store.glyphs(x.title);
      nameIndex=rangeIndex=0;
      vm.detailTitle=short(x.title);
      vm.detailCover=vm['cover'+index];vm.detailCoverCustom=vm['cover'+index+'Custom'];vm.detailCoverDefault=!vm.detailCoverCustom;
      vm.range='第'+details.ranges[0]+'章'+(details.ranges.length>1?' ›':'');
      vm.countText=details.total+' 章 · '+details.chars+' 字';
      vm.point=info.point?'第'+(info.point.ch+1)+'章 · '+(info.point.p+1)+'页':'尚未阅读';
      vm.readText='已读 '+details.completed+' 章 · '+details.percent+'%';
      vm.detailCoverPixels=false;
      show(vm,'details');
      if(coverPixels[index]){
        showThumbnail(vm,'detailCover',coverPixels[index],60,80,
          function(){return current(seq)&&mode==='details';});
      }
      });
    });
  });
}


function short(s, limit) {
  return Store.glyphs(s || '').slice(0, limit || 8).join('');
}

// Huawei SDK API6 JerryScript has no regex parser: equivalent ES5 scanners.
function ws(c){var n=c.charCodeAt(0);return n>=9&&n<=13||n===32||n===160||n===5760||n>=8192&&n<=8202||n===8232||n===8233||n===8239||n===8287||n===12288||n===65279;}
function normalizeLabel(s){var out='',pending=false;for(var i=0;i<s.length;i++){var c=s.charAt(i);if(ws(c)){if(out)pending=true;}else{if(pending){out+=' ';pending=false;}out+=c;}}return out;}
function skipSpaces(s,i){while(i<s.length&&ws(s.charAt(i)))i++;return i;}
function stripChapterPrefix(s){var i=0,start=0;
 if(s.charAt(0)==='第'){i=skipSpaces(s,1);start=i;while(i<s.length&&'零〇一二三四五六七八九十百千万两0123456789'.indexOf(s.charAt(i))>=0)i++;if(i===start)return s;i=skipSpaces(s,i);if(i>=s.length||'章回节'.indexOf(s.charAt(i))<0)return s;i++;}
 else if((s.slice(0,7)==='Chapter'||s.slice(0,7)==='chapter')&&s.charAt(7)===' '){i=skipSpaces(s,7);start=i;while(i<s.length&&'0123456789'.indexOf(s.charAt(i))>=0)i++;if(i===start)return s;}
 else return s;
 while(i<s.length&&(ws(s.charAt(i))||':：、.·-'.indexOf(s.charAt(i))>=0))i++;return s.slice(i);
}
function chapterName(x) {return normalizeLabel(x.ct||'') || '第' + (x.ch + 1) + '章';}

function compactTitle(x) {
  var label = chapterName(x);
  if (Store.glyphs(label).length > 8) {
    var name = stripChapterPrefix(label);
    if (name) label = name;
  }
  return short(label);
}

function show(vm, next) {
  stopTurn(vm);
  mode = next;
  vm.confirming=mode==='confirm';vm.deleting=mode==='deleting';
  vm.details=mode==='details';
  vm.shelf=mode==='books'&&items.length>0;
  vm.entries=!vm.shelf;
  vm.chapterList=next==='chapters';
  vm.searching=next==='search';
  vm.turnLabel=prefs.enabled&&!turnPaused?'暂停自动翻页':'开启自动翻页';
  vm.home = next === 'home';
  vm.menu = next === 'menu';
  vm.listing = next === 'books' || next === 'chapters' || next === 'marks';
  vm.reading = next === 'read';
  vm.loading = next === 'loading';
  vm.message = next === 'message';
  vm.empty = vm.listing && !items.length;
}

function invalidate() {
  loadSeq++;
  if (timer !== null) clearTimeout(timer);
  timer = null;
}

function home(vm) {
  invalidate();
  show(vm, 'home');
  shelfStart=0;history=null;details=null;coverPixels=[];
  catalog = []; books = []; items = []; rows = []; chapter = null;
}

function current(seq) {
  return alive && seq === loadSeq;
}

// Each stage yields one render turn before file I/O, verification or pagination.
function stage(vm, seq, label, progress, work) {
  if (!current(seq)) return;
  vm.task = label;
  vm.percent = progress;
  timer = setTimeout(function() {
    timer = null;
    if (current(seq)) work();
  }, 20);
}

function begin(vm) {
  invalidate();
  beforeLoad = mode;
  show(vm, 'loading');
  return loadSeq;
}

function failed(vm, text) {
  vm.task = text;
  show(vm, 'message');
}

function list(vm, next, title, data, start) {
  items = data;
  cursor = start || 0;
  show(vm, next);
  vm.title = title;
  var step=next==='books'?2:4;
  vm.hint=items.length?(Math.floor(cursor/step)+1)+' / '+Math.ceil(items.length/step):'';
  if(vm.shelf){shelfStart=cursor;loadCovers(vm);}
  vm.emptyText = next === 'marks' ? '还没有书签' : '书架为空';
  for (var i = 0; i < 4; i++) {
    var x = items[cursor + i], label = '';
    if (x) {
      if (next === 'books') label = short(x.title, 4);
      else if (next === 'chapters') label = compactTitle(x);
      else label = short(x.name, 6) + ' · ' + (x.p + 1);
    }
    vm['item' + i] = label;
    vm['has' + i] = !!x;
  }
}

function chapters(vm, book, at) {
  var data = catalog.filter(function(x) { return x.book === book; });
  data.sort(function(a, b) { return a.ch - b.ch; });
  var start = 0;
  for (var i = 0; i < data.length; i++) {
    if (data[i].ch === at) start = Math.floor(i / 4) * 4;
  }
  list(vm, 'chapters', '目录', data, start);
}

function find(mark) {
  for (var i = 0; i < catalog.length; i++) {
    if (catalog[i].book === mark.book && catalog[i].ch === mark.ch) return catalog[i];
  }
  return null;
}

function loadCatalog(vm, next) {
  if (mode === 'loading') return;
  var seq = begin(vm);
  stage(vm, seq, '读取书架', 15, function() {
    Store.shelf(function(data) {
      if (!current(seq)) return;
      if(!data){failed(vm,'读取书架失败');return;}
      catalog = data;
      books = [];
      var seen = {};
      for (var i = 0; i < data.length; i++) {
        var key = '$' + data[i].book;
        if (!seen[key]) books.push(data[i]);
        seen[key] = true;
      }
      if (next === 'books') {
        stage(vm, seq, '整理书架', 85, function() { list(vm, 'books', '书架', books); });
      } else if (next === 'marks') {
        stage(vm, seq, '读取书签', 55, function() {
          Store.marks(function(marks) {
            if (!current(seq)) return;
            var entries = [];
            for (var j = 0; j < marks.length; j++) {
              var mark = marks[j];
              if (mark.book === 'builtin') continue;
              var x = find(mark);
              mark.name = x ? compactTitle(x) : '未导入';
              entries.push(mark);
            }
            list(vm, 'marks', '书签', entries);
          });
        });
      } else {
        stage(vm, seq, '读取进度', 30, function() {
          Store.get('qr_progress_v1', function(s) {
            if (!current(seq)) return;
            var saved = null;
            try { saved = JSON.parse(s); } catch(e) {}
            var x = saved && find(saved);
            if (x) open(vm, x, saved.p, saved.v || 1, seq);
            else failed(vm, saved ? '章节未导入' : '暂无阅读进度');
          });
        });
      }
    });
  });
}

function display(vm) {
  show(vm, 'read');
  titlePage = 0;
  vm.title = compactTitle(chapter);
  for (var i = 0; i < 6; i++) vm['r' + i] = rows[page * 6 + i] || '　';
  vm.hint = (page + 1) + '/' + Math.ceil(rows.length / 6);
  Reading.record(history,chapter.book,chapter.ch,page,Math.ceil(rows.length/6));
  scheduleTurn(vm);
}

function open(vm, x, p, version, existing) {
  var seq = existing || begin(vm);
  stage(vm, seq, '读取章节', existing ? 45 : 18, function() {
    Store.openChapter(x, function(s) {
      if (!current(seq)) return;
      stage(vm, seq, '校验正文', 62, function() {
        if (s.length !== x.chars || Store.hash(s) !== x.h || Store.bytes(s) !== x.bytes) {
          failed(vm, '章节校验失败');
          return;
        }
        stage(vm, seq, '正在分页', 86, function() {
          var lines = Store.rows(s);
          if (version !== undefined) p = Store.mapPage(s, lines, p, version);
          Reading.history(x.book,function(info){
          if(!current(seq))return;
          history=info;
          chapter = x;
          rows = lines;
          page = Math.max(0, Math.min(Math.ceil(rows.length / 6) - 1, p || 0));
          display(vm);
          });
        });
      });
    }, function() { if (current(seq)) failed(vm, '无法读取章节'); });
  });
}

function choose(vm, i) {
  var x = items[cursor + i];
  if (!x) return;
  if (mode === 'books') chapters(vm, x.book);
  else if (mode === 'chapters') open(vm, x, 0);
  else if (mode === 'marks') {
    var target = find(x);
    if (target) open(vm, target, x.p, x.v || 2);
    else vm.hint = '章节未导入';
  }
}

function back(vm) {
  if(mode==='deleting')return;
  if(mode==='confirm'){show(vm,'details');if(coverPixels[detailIndex])showThumbnail(vm,'detailCover',coverPixels[detailIndex],60,80,function(){return alive&&mode==='details';});return;}
  invalidate();
  if (mode === 'home') { app.terminate(); return; }
  if (mode === 'search') { list(vm,'chapters','目录',items,cursor);return; }
  if (mode === 'loading' || mode === 'message') {
    if (beforeLoad === 'read' || beforeLoad === 'menu') display(vm);
    else if(beforeLoad==='books')list(vm,'books','书架',books,shelfStart);
    else if (beforeLoad === 'chapters' || beforeLoad === 'marks') show(vm, beforeLoad);
    else home(vm);
  } else if (mode === 'menu') display(vm);
  else if (mode === 'read') chapters(vm, chapter.book, chapter.ch);
  else if (mode === 'chapters'||mode==='details') list(vm,'books','书架',books,shelfStart);
  else home(vm);
}

function turn(vm, n) {
  if (mode === 'read') {
    var target = page + n;
    if (target >= 0 && target < Math.ceil(rows.length / 6)) {
      page = target;
      display(vm);
      return;
    }
    var adjacent = null;
    for (var i = 0; i < catalog.length; i++) {
      var x = catalog[i];
      if (x.book !== chapter.book || (x.ch - chapter.ch) * n <= 0) continue;
      if (!adjacent || (x.ch - adjacent.ch) * n < 0) adjacent = x;
    }
    if (adjacent) open(vm, adjacent, n < 0 ? 99999 : 0);
    else if(n<0)scheduleTurn(vm);
    else{stopTurn(vm);vm.hint='已到末页';}
  } else if (vm.listing) {
    var start=cursor+n*(mode==='books'?2:4);
    if (start >= 0 && start < items.length) list(vm, mode, vm.title, items, start);
  }
}

export default {
  data: {
    deleteProgress:"",confirming:false,deleting:false,shelf:false,entries:false,details:false,cover0Pixels:false,cover1Pixels:false,detailCoverPixels:false,cover0:'',cover1:'',cover0Custom:false,cover0Default:true,cover1Custom:false,cover1Default:true,
    detailCover:'',detailCoverCustom:false,detailCoverDefault:true,detailTitle:'',range:'',countText:'',point:'',readText:'',
    timeText:'--:--',batteryText:'--%',countdown:'',turnLabel:'开启自动翻页',
    home:true, menu:false, chapterList:false, searching:false, chapterNumber:'', searchNote:'', turnHelp:'', listing:false, reading:false, loading:false, message:false,
    title:'', hint:'', task:'', percent:0, empty:false, emptyText:'',
    item0:'', item1:'', item2:'', item3:'', has0:false, has1:false, has2:false, has3:false,
    r0:'', r1:'', r2:'', r3:'', r4:'', r5:''
  },
  onInit:function() {
    alive=true;hidden=false;turnPaused=false;home(this);updateSystem(this);
    var vm=this;
    Reading.preferences(function(saved){if(alive){prefs=saved;scheduleTurn(vm);}});
  },
  onHide:function(){hidden=true;stopTurn(this);clearTimeout(systemTimer);systemTimer=null;},
  onShow:function(){hidden=false;scheduleTurn(this);if(!systemTimer)updateSystem(this);},
  coverFailed0:function(){this.cover0Custom=false;this.cover0Default=true;},
  coverFailed1:function(){this.cover1Custom=false;this.cover1Default=true;},
  detailCoverFailed:function(){this.detailCoverCustom=false;this.detailCoverDefault=true;},
  askDelete:function(){
    if(mode==='details')show(this,'confirm');
  },
  deleteBook:function(){
    if(mode!=='confirm')return;
    var vm=this,id=items[cursor+detailIndex].book;
    vm.deleteProgress='';show(vm,'deleting');
    Store.removeBook(id,function(ok){
      if(!alive)return;
      if(!ok){beforeLoad='home';failed(vm,'删除未确认');return;}
      home(vm);loadCatalog(vm,'books');
    },function(i,total){if(alive)vm.deleteProgress=(i+1)+' / '+total;});
  },
  firstDetails:function(){detail(this,0);},
  secondDetails:function(){detail(this,1);},
  advanceName:function(){
    nameIndex=nameIndex+8>=details.title.length?0:nameIndex+8;
    this.detailTitle=details.title.slice(nameIndex,nameIndex+8).join('');
  },
  advanceRange:function(){
    rangeIndex=(rangeIndex+1)%details.ranges.length;
    this.range='第'+details.ranges[rangeIndex]+'章'+(details.ranges.length>1?' ›':'');
  },
  toggleTurn:function(){
    if(mode!=='menu')return;
    var vm=this,seq=loadSeq;
    Reading.preferences(function(saved){
      if(!current(seq)||mode!=='menu')return;
      prefs=saved;
      if(!prefs.enabled){vm.turnHelp='请先在设置中开启';return;}
      turnPaused=!turnPaused;
      display(vm);
    });
  },
  chapterSearch:function(){
    if(mode!=='chapters')return;
    this.chapterNumber='';
    this.searchNote='输入章节编号';
    show(this,'search');
  },
  searchDelete:function(){
    this.chapterNumber=this.chapterNumber.slice(0,-1);
    this.searchNote='输入章节编号';
  },
  searchChapter:function(){
    var target=Number(this.chapterNumber)-1;
    for(var i=0;i<items.length;i++){
      if(items[i].ch===target){
        show(this,'chapters');
        open(this,items[i],0);
        return;
      }
    }
    this.searchNote=target<0?'请输入章节编号':'本机未收录该章';
  },
  key0:function(){digit(this,'0');},
  key1:function(){digit(this,'1');},
  key2:function(){digit(this,'2');},
  key3:function(){digit(this,'3');},
  key4:function(){digit(this,'4');},
  key5:function(){digit(this,'5');},
  key6:function(){digit(this,'6');},
  key7:function(){digit(this,'7');},
  key8:function(){digit(this,'8');},
  key9:function(){digit(this,'9');},
  onDestroy:function() { alive = false; clearTimeout(systemTimer);systemTimer=null;stopTurn(this);invalidate(); },
  one:function() { choose(this, 0); },
  two:function() { choose(this, 1); },
  three:function() { choose(this, 2); },
  four:function() { choose(this, 3); },
  prev:function() { turn(this, -1); },
  next:function() { turn(this, 1); },
  back:function() { back(this); },
  main:function() { home(this); },
  library:function() { loadCatalog(this, 'books'); },
  marks:function() { loadCatalog(this, 'marks'); },
  resume:function() { loadCatalog(this, 'resume'); },
  settings:function() { router.replace({uri:'pages/settings/index'}); },
  link:function() { router.replace({uri:'pages/link/index'}); },
  openMenu:function() { if (mode === 'read') { this.turnHelp='';show(this, 'menu'); } },
  menuRead:function() { if (chapter) display(this); },
  menuContents:function() { if (chapter) chapters(this, chapter.book, chapter.ch); },
  nextTitle:function() {
    if (mode !== 'read') return;
    var letters = Store.glyphs(chapterName(chapter));
    this.title = letters.slice(titlePage, titlePage + 8).join('');
    titlePage = titlePage + 8 >= letters.length ? 0 : titlePage + 8;
  },
  addMark:function() {
    if(mode==='menu')display(this);
    if (mode !== 'read') return;
    var vm = this, seq = loadSeq;
    Store.mergeMarks([{book:chapter.book, ch:chapter.ch, p:page, v:3}], function(ok) {
      if (current(seq) && mode === 'read') vm.hint = ok ? '已保存书签' : '保存失败';
    });
  },
  swipe:function(e) {
    if (e.direction === 'right') back(this);
    else if (e.direction === 'up' && mode === 'read') this.openMenu();
    else if (this.listing && e.direction === 'up') turn(this, 1);
    else if (this.listing && e.direction === 'down') turn(this, -1);
  }
};
