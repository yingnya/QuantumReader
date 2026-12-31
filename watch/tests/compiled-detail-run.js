function assert(x){if(!x)throw Error('detail failed');}
page.book='QRsample01';page.shelfAt=2;page.onInit();drain();
assert(page.details&&page.detailTitle==='腕上时光');page.askDelete();assert(page.confirming);page.back();assert(page.details);
page.back();assert(route.uri==='pages/index/index'&&route.params.shelfAt===2);
page.askDelete();page.deleteBook();drain();assert(kv.qr_sample_removed==='yes'&&route.params.shelfAt===0);
print('BC detail sample statistics, cancel, return shelf, deletion and first shelf page PASS');
