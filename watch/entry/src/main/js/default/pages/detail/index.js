import router from '@system.router';
import Store from '../../common/ReaderStore.js';
import Reading from '../../common/Reading.js';
var alive=false,mode='loading',seq=0,details=null,nameIndex=0,rangeIndex=0,pixels='';
function show(vm,next){
 mode=next;vm.loading=next==='loading';vm.message=next==='message';vm.details=next==='details';vm.confirming=next==='confirm';vm.deleting=next==='deleting';
}
function shelf(vm,at){router.replace({uri:'pages/index/index',params:{returnShelf:true,shelfAt:at}});}
function fail(vm,text){vm.task=text;show(vm,'message');}
function valid(n){return alive&&seq===n;}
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
function draw(vm,n){
 if(pixels)showThumbnail(vm,'detailCover',pixels,60,80,function(){return valid(n)&&mode==='details';});
}
function load(vm){
 var n=++seq;vm.task='统计书籍';vm.percent=30;show(vm,'loading');
 setTimeout(function(){
  if(!valid(n))return;
  Store.shelf(function(catalog){
   if(!valid(n))return;
   if(!catalog){fail(vm,'读取书架失败');return;}
   Reading.history(vm.book,function(info){
    if(!valid(n))return;
    Store.stored(catalog,vm.book,function(i,total){if(!valid(n))return false;vm.percent=30+Math.floor(i*65/total);return true;},function(entries){
     if(!valid(n))return;
     if(!entries.length){fail(vm,'未找到章节');return;}
     details=Reading.summary(entries,vm.book,info);details.title=Store.glyphs(entries[0].title);
     nameIndex=rangeIndex=0;vm.detailTitle=details.title.slice(0,8).join('');
     vm.range='第'+details.ranges[0]+'章'+(details.ranges.length>1?' ›':'');
     vm.countText=details.total+' 章 · '+details.chars+' 字';
     vm.point=info.point?'第'+(info.point.ch+1)+'章 · '+(info.point.p+1)+'页':'尚未阅读';
     vm.readText='已读 '+details.completed+' 章 · '+details.percent+'%';
     vm.detailCover='';vm.detailCoverCustom=false;vm.detailCoverDefault=true;vm.detailCoverPixels=false;pixels='';
     show(vm,'details');
     Store.cover(vm.book,function(src,p){
      if(!valid(n))return;
      if(p){pixels=p;if(mode==='details')draw(vm,n);}
      else if(src.indexOf('internal://')===0){vm.detailCover=src;vm.detailCoverDefault=false;vm.detailCoverCustom=true;}
     });
    });
   });
  });
 },20);
}
export default {
 data:{book:'',shelfAt:0,loading:true,message:false,task:'统计书籍',percent:30,details:false,confirming:false,deleting:false,deleteProgress:'',detailTitle:'',detailCover:'',detailCoverCustom:false,detailCoverDefault:true,detailCoverPixels:false,range:'',countText:'',point:'',readText:''},
 onInit:function(){alive=true;load(this);},
 onDestroy:function(){alive=false;seq++;pixels='';details=null;},
 back:function(){
  if(mode==='deleting')return;
  if(mode==='confirm'){show(this,'details');draw(this,seq);return;}
  if(mode==='message'&&this.task==='删除未确认'){router.replace({uri:'pages/index/index'});return;}
  shelf(this,this.shelfAt);
 },
 library:function(){shelf(this,0);},
 swipe:function(e){if(e.direction==='right')this.back();},
 detailCoverFailed:function(){this.detailCoverCustom=false;this.detailCoverDefault=true;},
 askDelete:function(){if(mode==='details')show(this,'confirm');},
 deleteBook:function(){
  if(mode!=='confirm')return;
  var vm=this,id=vm.book;
  vm.deleteProgress='';show(vm,'deleting');
  Store.removeBook(id,function(ok){
   if(!alive)return;
   if(!ok){fail(vm,'删除未确认');return;}
   shelf(vm,0);
  },function(i,total){if(alive)vm.deleteProgress=(i+1)+' / '+total;});
 },
  advanceName:function(){
    nameIndex=nameIndex+8>=details.title.length?0:nameIndex+8;
    this.detailTitle=details.title.slice(nameIndex,nameIndex+8).join('');
  },
  advanceRange:function(){
    rangeIndex=(rangeIndex+1)%details.ranges.length;
    this.range='第'+details.ranges[rangeIndex]+'章'+(details.ranges.length>1?' ›':'');
  },
};
