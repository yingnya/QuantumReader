var page,tm={},seq=0,body='',catalog='',kv={};
function ViewModel(s){page=s;for(var k in s.data)s[k]=s.data[k];delete s.data;return s;}
function setTimeout(fn,ms){tm[++seq]=[fn,ms];return seq;}
function clearTimeout(i){delete tm[i];}
function drain(){for(var i=0;i<20;i++){var more=false;for(var k in tm){var t=tm[k];if(t&&t[1]<1000){delete tm[k];t[0]();more=true;}}if(!more)return;}}
function requireNative(n){if(n==='system.file')return {readText:function(o){if(o.uri.indexOf('catalog')>=0){o.success({text:catalog});return;}o.success({text:body});},get:function(o){o.fail();}};if(n==='system.storage')return {get:function(o){o.success(kv[o.key]||o.default||'');},set:function(o){kv[o.key]=o.value;o.success();}};return {};}
