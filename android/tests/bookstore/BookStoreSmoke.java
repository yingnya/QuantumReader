package com.quantstrato.linkdirect;
import java.io.*;import java.nio.file.*;import java.util.*;import java.util.zip.*;
public class BookStoreSmoke{
 static void put(ZipOutputStream z,String n,String s)throws Exception{z.putNextEntry(new ZipEntry(n));z.write(s.getBytes("UTF-8"));z.closeEntry();}
 public static void main(String[] a)throws Exception{
 File root=Files.createTempDirectory("bookstore").toFile();try{
 BookStore s=new BookStore(root);String text="第一章 开始\n第一段🙂\n\n第二段\n"+"甲".repeat(11998)+"🙂"+"乙".repeat(100)+"\n第二章 末尾\n结束";
 BookStore.Book b=s.importBook(new ByteArrayInputStream(text.getBytes("UTF-8")),"test.txt");if(b.chapters.size()!=3)throw new Error("split "+b.chapters.size());StringBuilder all=new StringBuilder();for(BookStore.Chapter c:b.chapters){String x=c.text();if(x.length()>12000||Character.isHighSurrogate(x.charAt(x.length()-1))||Character.isLowSurrogate(x.charAt(0)))throw new Error("bad boundary");all.append(x);}if(!all.toString().contains("第一段🙂\n\n第二段")||!all.toString().endsWith("结束"))throw new Error("paragraph missing");if(!s.importBook(new ByteArrayInputStream(text.getBytes("UTF-8")),"again.txt").id.equals(b.id))throw new Error("id");
 ByteArrayOutputStream zip=new ByteArrayOutputStream();try(ZipOutputStream z=new ZipOutputStream(zip)){put(z,"META-INF/container.xml","<container><rootfiles><rootfile full-path='OPS/book.opf'/></rootfiles></container>");put(z,"OPS/book.opf","<package><metadata><title>EPUB Test</title></metadata><manifest><item id='a' href='a.xhtml' media-type='application/xhtml+xml'/><item id='b' href='b.xhtml' media-type='application/xhtml+xml'/></manifest><spine><itemref idref='b'/><itemref idref='a'/></spine></package>");put(z,"OPS/a.xhtml","<html><body><p>A</p></body></html>");put(z,"OPS/b.xhtml","<html><body><p>B</p><p></p><p>C🙂</p><img src='x'/></body></html>");}
 BookStore.Book e=s.importBook(new ByteArrayInputStream(zip.toByteArray()),"test.epub");if(!e.title.equals("EPUB Test")||!e.chapters.get(0).text().equals("B\n\nC🙂\n")||!e.chapters.get(1).text().equals("A\n"))throw new Error("EPUB spine or paragraphs");
 File big=new File(root,"huge.txt");try(OutputStream o=new FileOutputStream(big)){byte[] block=new byte[1024*1024];Arrays.fill(block,(byte)'x');for(int i=0;i<51;i++)o.write(block);}BookStore.Book large=s.importBook(new FileInputStream(big),"large.txt");long count=0;for(BookStore.Chapter c:large.chapters)count+=c.chars;if(count!=51L*1024*1024)throw new Error("large mismatch");System.out.println("TXT Unicode, paragraph, stable ID, EPUB spine+blank lines, 51MiB TXT streaming PASS; chapters="+large.chapters.size());
 }finally{BookStore.wipe(root);}
 }
}
