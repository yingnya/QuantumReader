import Reading from '../../common/Reading.js';
import router from '@system.router';
import Store from '../../common/ReaderStore.js';

var alive = false, timeout = null, request = 0;

function size(n) {
  if (n < 1024) return n + ' B';
  var unit = 1024, label = ' KiB';
  if (n >= 1073741824) { unit = 1073741824; label = ' GiB'; }
  else if (n >= 1048576) { unit = 1048576; label = ' MiB'; }
  return (Math.round(10 * n / unit) / 10) + label;
}

function refresh(vm) {
  if (vm.busy) return;
  var id = ++request, done = 0;
  vm.busy = true;
  vm.ready = false;
  vm.percent = 12;
  vm.used = '正文占用未知';
  vm.free = '剩余空间未知';
  function valid() { return alive && request === id && vm.busy; }
  function finish() {
    if (!valid()) return;
    clearTimeout(timeout);
    timeout = null;
    vm.busy = false;
    vm.ready = true;
  }
  function advance() {
    done++;
    vm.percent = done === 1 ? 55 : 100;
    if (done === 2) finish();
  }
  timeout = setTimeout(finish, 2500);
  Store.list(function(catalog, ok) {
    if (!valid()) return;
    var used = 0;
    for (var i = 0; i < catalog.length; i++) {
      if (Store.int(catalog[i].bytes, 1, 36000)) used += catalog[i].bytes;
    }
    vm.used = ok ? '正文 ' + size(used) : '暂无已登记正文';
    advance();
  });
  // Optional firmware extension. Standard Lite API 6 has no guaranteed free-space query.
  var replied = false;
  function space(result) {
    if (replied || !valid()) return;
    replied = true;
    var bytes = result && result.availableStorage;
    if (Store.int(bytes, 0, 9007199254740991)) vm.free = '剩余 ' + size(bytes);
    advance();
  }
  try {
    var device = typeof requireModule === 'function' ? requireModule('@system.device') : null;
    if (device && typeof device.getAvailableStorage === 'function') {
      device.getAvailableStorage({success:space, fail:function() { space(null); }});
    } else space(null);
  } catch(e) { space(null); }
}

function show(vm, view) {
  vm.turns = view==='turns';
  vm.settings = view === 'settings';
  vm.about = view === 'about';
  vm.qr = view === 'qr';
}

export default {
  data: {
    turns:false,enabled:false,seconds:15,intervalText:'15 秒',turnState:'已关闭',
    settings:true, about:false, qr:false, busy:false, ready:false, percent:0,
    used:'正文占用未知', free:'剩余空间未知'
  },
  onInit:function() {
    alive=true;show(this,'settings');refresh(this);
    var vm=this;
    Reading.preferences(function(p){
      if(!alive)return;
      vm.seconds=p.seconds;vm.intervalText=p.seconds+' 秒';vm.enabled=p.enabled;vm.turnState=p.enabled?'已开启':'已关闭';
    });
  },
  turnOptions:function(){show(this,'turns');},
  save:function(){
    this.intervalText=this.seconds+' 秒';
    this.turnState=this.enabled?'已开启':'已关闭';
    Reading.savePreferences({enabled:this.enabled,seconds:this.seconds});
  },
  toggle:function(){this.enabled=!this.enabled;this.save();},
  shorter:function(){this.seconds=Math.max(3,this.seconds-1);this.save();},
  longer:function(){this.seconds=Math.min(120,this.seconds+1);this.save();},
  onDestroy:function() { alive = false; request++; clearTimeout(timeout); timeout = null; },
  refresh:function() { refresh(this); },
  connect:function() { router.replace({uri:'pages/link/index'}); },
  openAbout:function() { show(this, 'about'); },
  github:function() { show(this, 'qr'); },
  back:function() {
    if (this.qr) show(this, 'about');
    else if (this.about||this.turns) show(this, 'settings');
    else router.replace({uri:'pages/index/index'});
  },
  swipe:function(e) { if (e.direction === 'right') this.back(); }
};
