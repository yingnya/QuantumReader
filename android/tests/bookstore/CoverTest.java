package com.quantstrato.linkdirect;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.zip.*;
import javax.imageio.ImageIO;

public class CoverTest {
  private static byte[] png(int color) throws Exception {
    BufferedImage image = new BufferedImage(6, 8, BufferedImage.TYPE_INT_RGB);
    image.setRGB(0, 0, color);
    ByteArrayOutputStream result = new ByteArrayOutputStream();
    ImageIO.write(image, "png", result);
    return result.toByteArray();
  }

  private static void put(ZipOutputStream zip, String name, byte[] content) throws IOException {
    zip.putNextEntry(new ZipEntry(name));
    zip.write(content);
    zip.closeEntry();
  }

  private static byte[] epub(String metadata, String items, String guide) throws Exception {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipOutputStream z = new ZipOutputStream(bytes)) {
      BookStoreSmoke.put(z,"META-INF/container.xml","<container><rootfile full-path='OPS/package.opf'/></container>");
      BookStoreSmoke.put(z,"OPS/package.opf","<package><metadata>"+metadata+"</metadata><manifest>"
          +"<item id='story' href='c.xhtml' media-type='application/xhtml+xml'/>"+items
          +"</manifest><spine><itemref idref='story'/></spine>"+guide+"</package>");
      BookStoreSmoke.put(z,"OPS/c.xhtml","<html><body><p>正文</p></body></html>");
      BookStoreSmoke.put(z,"OPS/pages/front.xhtml","<html xmlns='http://www.w3.org/1999/xhtml'><body><svg xmlns='http://www.w3.org/2000/svg' xmlns:xlink='http://www.w3.org/1999/xlink'><image xlink:href='../img/art%201.png'/></svg></body></html>");
      BookStoreSmoke.put(z,"OPS/pages/front", "<html><body><img src='../img/broken.png'/><img src='../img/art%201.png'/></body></html>");
      BookStoreSmoke.put(z,"OPS/img/broken.png","this is not a PNG");
      put(z,"OPS/img/art 1.png",png(0x987654));
      put(z,"OPS/img/cover.png",png(0x123456));
    }
    return bytes.toByteArray();
  }

  private static BookStore.Book check(BookStore store,byte[] data,int expected)throws Exception{
    BookStore.Book book=store.importBook(new ByteArrayInputStream(data),"test.epub");
    if(!book.chapters.get(0).text().equals("正文\n"))throw new AssertionError("text changed");
    if(expected<0){
      if(book.cover!=null)throw new AssertionError("unexpected artwork");
    }else if(book.cover==null||(ImageIO.read(book.cover).getRGB(0,0)&0xffffff)!=expected){
      throw new AssertionError("wrong cover");
    }
    return book;
  }

  public static void main(String[] args)throws Exception{
    File dir=Files.createTempDirectory("epub-art").toFile();
    try{
      BookStore store=new BookStore(dir);
      String image="<item id='real' href='img/art%201.png' media-type='image/png' ";
      String fallback="<item id='cover' href='img/cover.png' media-type='image/png'/>";
      byte[] modern=epub("",fallback+image+"properties='nav-icon cover-image'/>","");
      BookStore.Book original=check(store,modern,0x987654);
      File index=new File(dir,original.id+"/index");
      byte[] oldIndex=Files.readAllBytes(index.toPath());
      Files.write(original.cover.toPath(),new byte[]{1,2,3});
      BookStore.Book updated=check(store,modern,0x987654);
      if(!updated.id.equals(original.id)||!Arrays.equals(oldIndex,Files.readAllBytes(index.toPath()))
         ||store.list().size()!=1||store.list().get(0).cover==null)throw new AssertionError("upgrade");
      store.remove(updated);
      if(updated.cover.exists())throw new AssertionError("orphaned cover");
      check(store,epub("<meta name='cover' content='real'/>",fallback+image+"/>",""),0x987654);
      check(store,epub("","","<guide><reference type='cover' href='pages/front.xhtml#start'/></guide>"),0x987654);
      check(store,epub("<meta name='cover' content='front'/>",
        "<item id='front' href='pages/front' media-type='application/xhtml+xml'/>",""),0x987654);
      check(store,epub("","<item properties='cover-image' href='img/broken.png' media-type='image/png'/>"+fallback,""),0x123456);
      check(store,epub("",fallback,""),0x123456);
      check(store,epub("",image+"/>",""),-1);
      check(store,epub("","<item properties='cover-image' href='missing.png' media-type='image/png'/>",""),-1);
      check(store,epub("","<item properties='cover-image' href='https://example.invalid/a.png' media-type='image/png'/>",""),-1);
      if(store.importBook(new ByteArrayInputStream("内容".getBytes("UTF-8")),"test.txt").cover!=null)throw new AssertionError("TXT");
      System.out.println("PASS EPUB 3, EPUB 2, SVG wrapper, escaped path, fallback, TXT, old index, restart and removal");
    }finally{ BookStore.wipe(dir); }
  }
}
