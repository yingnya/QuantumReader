package com.quantstrato.linkdirect;
import java.io.*;
public class GroupTest {
public static void main(String[] args)throws Exception{File fixtures=new File(args.length>0?args[0]:"tests/bookstore/fixtures");File dir=java.nio.file.Files.createTempDirectory("reader-groups").toFile();BookStore bs=new BookStore(dir);for(String f:new String[]{"nav","ncx"}) {BookStore.Book b=bs.importBook(new FileInputStream(new File(fixtures,f+".epub")),f+".epub");if(b.chapters.size()!=3)throw new AssertionError("count "+b.chapters.size());if(!b.chapters.get(0).group.equals("卷一")||!b.chapters.get(1).group.equals("卷一")||!b.chapters.get(0).title.equals("章甲")||!b.chapters.get(1).title.equals("章乙")||!b.chapters.get(0).text().equals("正文甲\n")||!b.chapters.get(1).text().equals("正文乙\n"))throw new AssertionError("metadata/text mismatch "+f); }
try{bs.importBook(new FileInputStream(new File(fixtures,"bad.epub")),"bad.epub");throw new AssertionError("duplicate chapter accepted");}catch(IOException e){if(!e.getMessage().contains("路径重复"))throw e;}
System.out.println("PASS duplicate cover, reject duplicate body, EPUB3 NAV + EPUB2 NCX volumes and same-file anchor split");}}
