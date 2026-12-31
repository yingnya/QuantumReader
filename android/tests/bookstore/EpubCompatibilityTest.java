package com.quantstrato.linkdirect;

import java.io.*;
import java.nio.file.Files;
import java.util.zip.ZipOutputStream;

public class EpubCompatibilityTest {
  static byte[] sample(String declaration) throws IOException {
    ByteArrayOutputStream data = new ByteArrayOutputStream();
    try (ZipOutputStream z = new ZipOutputStream(data)) {
      add(z, "META-INF/container.xml", "<container><rootfile full-path='index.opf'/></container>");
      add(
          z,
          "index.opf",
          "<package><manifest><item id='a' href='a.xhtml' media-type='application/xhtml+xml'/><item"
              + " id='b' href='b.xhtml'"
              + " media-type='application/xhtml+xml'/></manifest><spine><itemref"
              + " idref='a'/><itemref idref='b'/></spine></package>");
      add(
          z,
          "a.xhtml",
          "<?xml version='1.0' encoding='UTF-8'?><!-- before -->"
              + declaration
              + "<html"
              + " xmlns='http://www.w3.org/1999/xhtml'><head><title>书名</title></head><body><h2>第一章"
              + " <span>雾中</span></h2><p>读者 &amp; 朋友</p></body></html>");
      add(
          z,
          "b.xhtml",
          "<!DOCTYPE html><html><head><title>海上</title></head><body><p>第二段</p></body></html>");
    }
    return data.toByteArray();
  }

  static void add(ZipOutputStream zip, String name, String xml) throws IOException {
    zip.putNextEntry(new java.util.zip.ZipEntry(name));
    zip.write(xml.getBytes("UTF-8"));
    zip.closeEntry();
  }

  public static void main(String[] args) throws Exception {
    File dir = Files.createTempDirectory("reader-xhtml").toFile();
    try {
      BookStore store = new BookStore(dir);
      byte[] data =
          sample(
              "<!DOCTYPE html PUBLIC '-//W3C//DTD XHTML 1.1//EN'"
                  + " 'https://example.invalid/test.dtd'>");
      BookStore.Book book = store.importBook(new ByteArrayInputStream(data), "sample.epub");
      if (!book.format.equals("EPUB")
          || !book.chapters.get(0).title.equals("第一章 雾中")
          || !book.chapters.get(1).title.equals("海上")) throw new AssertionError("XHTML titles");
      File oldDir = new File(dir, book.id);
      Files.delete(new File(oldDir, "metadata").toPath());
      try (DataOutputStream old =
          new DataOutputStream(new FileOutputStream(new File(oldDir, "index")))) {
        old.writeUTF(book.title);
        old.writeInt(book.chapters.size());
        for (BookStore.Chapter c : book.chapters) {
          old.writeUTF("第 " + (c.ch + 1) + " 章");
          old.writeInt(c.chars);
          old.writeInt(c.bytes);
        }
      }
      BookStore.Book updated = store.importBook(new ByteArrayInputStream(data), "sample.epub");
      if (!updated.id.equals(book.id)
          || !updated.chapters.get(0).title.equals("第一章 雾中")
          || !updated.chapters.get(0).text().equals("第一章 雾中\n读者 & 朋友\n"))
        throw new AssertionError("upgrade");
      try {
        store.importBook(
            new ByteArrayInputStream(sample("<!DOCTYPE html [<!ENTITY x 'test'>]>")),
            "invalid.epub");
        throw new AssertionError("internal subset");
      } catch (IOException expected) {
        if (!expected.getMessage().contains("实体")) throw expected;
      }
      if (store.list().size() != 1) throw new AssertionError("import rollback");
      store.remove(updated);
      if (!store.list().isEmpty()) throw new AssertionError("shelf removal");
      System.out.println(
          "PASS safe XHTML, heading/title fallback, metadata upgrade, rollback, shelf removal");
    } finally {
      BookStore.wipe(dir);
    }
  }
}
