function assert(x){if(!x)throw Error('failed');}
var h=0;for(var i=0;i<361;i++)body+='x';body+='"<>;6;,';for(i=0;i<body.length;i++)h=(h*31+body.charCodeAt(i))>>>0;
assert(body.length===368&&h===668143000);
var book='0123456789abcdef01234567';
for(var j=0;j<3;j++)catalog+=JSON.stringify({id:100000+j,book:book,ch:j,title:'书名',ct:'第'+j+'章',uri:'internal://app/qr_legacy_'+j,h:h,bytes:368,chars:368})+'\n';
page.onInit();tick(500);tick(100);tick(100);send({t:'r_status_req',id:1});assert(last.t==='r_status');
send({t:'r_have_req',id:2,book:book,ch:0,h:668143000,bytes:368,ct:'第0章'});assert(last.t==='r_have'&&last.committed);print('BC exact 368B/hash668143000 legacy have PASS');
var before=reads;mode=1;send({t:'r_have_req',id:3,book:book,ch:0,h:668143000,bytes:368});assert(last.t==='r_have'&&last.committed&&reads===before);
send({t:'r_have_req',id:4,book:book,ch:3,h:668143000,bytes:368});assert(last.t==='r_have'&&!last.committed&&reads===before);
print('BC hot legacy query no file calls PASS');
mode=0;catalog='';send({t:'r_status_req',id:5});assert(last.t==='r_status');before=reads;mode=1;
send({t:'r_have_req',id:6,book:book,ch:0,h:668143000,bytes:368});assert(last.t==='r_have'&&!last.committed&&reads===before);print('BC fresh query no file calls PASS');
