function assert(x){if(!x)throw Error('failed');}
var h=0;for(var i=0;i<368;i++){body+='a';h=(h*31+97)>>>0;}
catalog=JSON.stringify({book:'Book1234',ch:0,title:'书',ct:'章节',uri:'internal://app/qr_legacy_0',h:h,bytes:368,chars:368,count:368})+'\n';
page.onInit();page.library();drain();assert(page.title==='书架'&&page.cover0Default&&!page.cover0Custom);page.one();drain();assert(page.title==='目录');page.one();drain();assert(page.reading&&page.r0.length>0);print('BC legacy index opening/reading: PASS');
