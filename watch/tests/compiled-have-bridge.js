var page,listener,last,tm={},seq=0,body='',catalog='',mode=0,reads=0;
function ViewModel(s){page=s;for(var k in s.data)s[k]=s.data[k];delete s.data;return s;}
function setTimeout(fn,ms){tm[++seq]=[fn,ms];return seq;}
function clearTimeout(i){delete tm[i];}
function tick(ms){for(var k in tm){var t=tm[k];if(t&&t[1]===ms){delete tm[k];t[0]();}}}
function requireNative(n){if(n==='system.file')return {readText:function(o){reads++;if(mode===1)return;if(o.uri.indexOf('catalog')>=0){o.success({text:catalog});return;}if(mode===1)return;if(mode===2){o.fail('',300);return;}o.success({text:body});}};return {};}
var FeatureAbility={subscribeMsg:function(o){listener=o.success;},sendMsg:function(o){last=JSON.parse(o.message);o.success();}};
function send(m){listener({message:JSON.stringify(m)});}
