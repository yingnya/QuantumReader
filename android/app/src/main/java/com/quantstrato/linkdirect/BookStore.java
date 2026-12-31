package com.quantstrato.linkdirect;

import java.io.*;
import java.nio.charset.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;
import javax.xml.parsers.*;
import org.w3c.dom.*;
import org.xml.sax.*;
import org.xml.sax.helpers.DefaultHandler;

public final class BookStore {
  public static final int MAX_CHARS = 12000, MAX_BATCH = 20;
  private static final long MAX_INPUT = 128L * 1024 * 1024, MAX_EXPANDED = 256L * 1024 * 1024;
  public final File root;

  public BookStore(File root) {
    this.root = root;
    root.mkdirs();
  }

  public static class Chapter {
    public final int ch, chars, bytes;
    public String title;
    public String group = "未分卷";
    final File file;

    Chapter(int i, String t, int c, int b, File f) {
      ch = i;
      title = t;
      chars = c;
      bytes = b;
      file = f;
    }

    public String text() throws IOException {
      ByteArrayOutputStream o = new ByteArrayOutputStream();
      try (InputStream in = new FileInputStream(file)) {
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) >= 0) o.write(buf, 0, n);
      }
      return new String(o.toByteArray(), "UTF-8");
    }
  }

  public static class Book {
    public final String id, title, format;
    public final List<Chapter> chapters;
    final File cover;

    Book(File dir, String t, List<Chapter> c, String type) {
      format = type;
      id = dir.getName();
      File art = new File(dir, EpubCover.FILE);
      cover = "EPUB".equals(type) && art.isFile() ? art : null;
      title = t;
      chapters = c;
    }
  }

  static String clip(String s) {
    s = s == null ? "" : s.trim();
    if (s.length() > 100) {
      int n = 100;
      if (Character.isHighSurrogate(s.charAt(n - 1))) n--;
      s = s.substring(0, n);
    }
    return s;
  }

  public List<Book> list() {
    List<Book> out = new ArrayList<>();
    File[] fs = root.listFiles();
    if (fs != null)
      for (File dir : fs) {
        if (!dir.getName().matches("[a-f0-9]{24}") || !new File(dir, "index").isFile()) continue;
        try {
          out.add(load(dir));
        } catch (Exception ignored) {
        }
      }
    Collections.sort(out, (a, b) -> a.title.compareTo(b.title));
    return out;
  }

  Book load(File dir) throws IOException {
    try (DataInputStream d =
        new DataInputStream(new BufferedInputStream(new FileInputStream(new File(dir, "index"))))) {
      String title = d.readUTF();
      int count = d.readInt();
      if (count < 1 || count > 100000) throw new IOException("索引错误");
      List<Chapter> c = new ArrayList<>();
      for (int i = 0; i < count; i++) {
        String ct = d.readUTF();
        int chars = d.readInt(), bytes = d.readInt();
        File f = new File(dir, i + ".txt");
        if (chars < 0 || chars > MAX_CHARS || f.length() != bytes) throw new IOException("章节损坏");
        c.add(new Chapter(i, ct, chars, bytes, f));
      }
      try (DataInputStream g = new DataInputStream(new FileInputStream(new File(dir, "groups")))) {
        for (Chapter x : c) x.group = g.readUTF();
      } catch (IOException ignored) {
      }
      String format = "图书";
      File info = new File(dir, "metadata");
      if (info.isFile())
        try (DataInputStream in =
            new DataInputStream(new BufferedInputStream(new FileInputStream(info)))) {
          format = in.readUTF();
          for (Chapter item : c) {
            item.title = in.readUTF();
            item.group = in.readUTF();
          }
        }
      return new Book(dir, title, c, format);
    }
  }

  void remove(Book book) throws IOException {
    if (!book.id.matches("[a-f0-9]{24}")) throw new IOException("书籍编号无效");
    File dir = new File(root, book.id), trash = new File(root, "removed-" + UUID.randomUUID());
    if (!dir.renameTo(trash)) throw new IOException("无法移除书籍");
    wipe(trash);
  }

  private static void saveMetadata(File dir, Writer writer, String type) throws IOException {
    try (DataOutputStream out =
        new DataOutputStream(
            new BufferedOutputStream(new FileOutputStream(new File(dir, "metadata"))))) {
      out.writeUTF(type);
      for (Chapter c : writer.chapters) {
        out.writeUTF(c.title);
        out.writeUTF(c.group);
      }
    }
  }

  public Book importBook(InputStream input, String name) throws Exception {
    File temp = File.createTempFile("import-", ".tmp", root);
    File work = new File(root, "stage-" + UUID.randomUUID());
    work.mkdir();
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      long total = 0;
      try (InputStream in = input;
          OutputStream out = new BufferedOutputStream(new FileOutputStream(temp))) {
        byte[] b = new byte[32768];
        int n;
        while ((n = in.read(b)) != -1) {
          total += n;
          if (total > MAX_INPUT) throw new IOException("文件超过128 MiB");
          out.write(b, 0, n);
          digest.update(b, 0, n);
        }
      }
      StringBuilder id = new StringBuilder();
      for (byte b : digest.digest()) id.append(String.format(Locale.ROOT, "%02x", b & 255));
      File dest = new File(root, id.substring(0, 24));
      boolean existing = new File(dest, "index").isFile();
      boolean isEpub = name.toLowerCase(Locale.ROOT).endsWith(".epub");
      boolean indexed = existing && new File(dest, "metadata").isFile();
      if (indexed && !isEpub) return load(dest);
      String title = clip(name.replaceFirst("(?i)\\.(txt|epub)$", ""));
      if (title.isEmpty()) title = "未命名书籍";
      Writer w = new Writer(work);
      if (isEpub) {
        title = epub(temp, w, title, indexed);
        if (indexed) {
          installCover(work, dest);
          return load(dest);
        }
      } else txt(temp, w);
      w.finish();
      if (w.chapters.isEmpty()) throw new IOException("未找到正文");
      saveMetadata(work, w, isEpub ? "EPUB" : "TXT");
      if (existing) {
        // Preserve chapter numbers and saved reading positions on older imports.
        Book old = load(dest);
        if (old.chapters.size() != w.chapters.size()) throw new IOException("新旧分章不同，已保留原书");
        for (Chapter c : old.chapters)
          if (!c.text().equals(w.chapters.get(c.ch).text())) throw new IOException("章节内容变化，已保留原书");
        if (!new File(work, "metadata").renameTo(new File(dest, "metadata")))
          throw new IOException("无法更新目录");
        installCover(work, dest);
        return load(dest);
      }
      try (DataOutputStream d =
          new DataOutputStream(
              new BufferedOutputStream(new FileOutputStream(new File(work, "index"))))) {
        d.writeUTF(title);
        d.writeInt(w.chapters.size());
        for (Chapter c : w.chapters) {
          d.writeUTF(c.title);
          d.writeInt(c.chars);
          d.writeInt(c.bytes);
        }
      }
      try (DataOutputStream g =
          new DataOutputStream(new FileOutputStream(new File(work, "groups")))) {
        for (Chapter x : w.chapters) g.writeUTF(x.group);
      }
      if (!work.renameTo(dest)) throw new IOException("无法保存书库");
      return load(dest);
    } finally {
      temp.delete();
      wipe(work);
    }
  }

  private static void installCover(File work, File dest) throws IOException {
    File image = new File(work, EpubCover.FILE);
    if (image.isFile() && !image.renameTo(new File(dest, EpubCover.FILE)))
      throw new IOException("封面保存失败，可重新导入原书");
  }

  static void wipe(File f) {
    if (f.isDirectory()) {
      File[] fs = f.listFiles();
      if (fs != null) for (File x : fs) wipe(x);
    }
    f.delete();
  }

  static class Writer {
    final File dir;
    final List<Chapter> chapters = new ArrayList<>();
    String title = "正文", group = "未分卷";
    StringBuilder buffer = new StringBuilder();
    int part = 0;

    Writer(File d) {
      dir = d;
    }

    void chapter(String title) throws IOException {
      flush();
      this.title = clip(title);
      part = 0;
    }

    void add(String text) throws IOException {
      for (int i = 0; i < text.length(); ) {
        int cp = text.codePointAt(i);
        int n = Character.charCount(cp);
        if (n == 1
            && (Character.isHighSurrogate(text.charAt(i))
                || Character.isLowSurrogate(text.charAt(i)))) cp = 0xfffd;
        if (buffer.length() + n > MAX_CHARS) flush();
        buffer.appendCodePoint(cp);
        i += n;
      }
    }

    void flush() throws IOException {
      if (buffer.length() == 0) return;
      if (chapters.size() >= 100000) throw new IOException("章节过多");
      int i = chapters.size();
      String label = clip(title + (part == 0 ? "" : " · " + (part + 1)));
      byte[] bytes = buffer.toString().getBytes("UTF-8");
      File f = new File(dir, i + ".txt");
      try (FileOutputStream out = new FileOutputStream(f)) {
        out.write(bytes);
      }
      Chapter item = new Chapter(i, label, buffer.length(), bytes.length, f);
      item.group = group;
      chapters.add(item);
      buffer.setLength(0);
      part++;
    }

    void finish() throws IOException {
      flush();
    }
  }

  private static boolean heading(String s) {
    return s.trim()
        .matches(
            "(?i)(第[零一二三四五六七八九十百千万两0-9]+[章节回卷部].{0,90}|chapter\\s+\\d+.{0,90}|序章|楔子|尾声|后记|番外.{0,50})");
  }

  static Charset detect(File f) throws IOException {
    try (InputStream in = new FileInputStream(f)) {
      int a = in.read(), b = in.read(), c = in.read();
      if (a == 255 && b == 254) return Charset.forName("UTF-16LE");
      if (a == 254 && b == 255) return Charset.forName("UTF-16BE");
      if (a == 239 && b == 187 && c == 191) return Charset.forName("UTF-8");
    }
    try (Reader r =
        new InputStreamReader(
            new FileInputStream(f),
            Charset.forName("UTF-8").newDecoder().onMalformedInput(CodingErrorAction.REPORT))) {
      char[] c = new char[8192];
      while (r.read(c) != -1) {}
      return Charset.forName("UTF-8");
    } catch (CharacterCodingException e) {
      return Charset.forName("GB18030");
    }
  }

  static void txt(File f, Writer w) throws IOException {
    try (PushbackReader r =
        new PushbackReader(
            new BufferedReader(new InputStreamReader(new FileInputStream(f), detect(f))), 2)) {
      StringBuilder line = new StringBuilder();
      int ch;
      boolean first = true, longLine = false;
      while ((ch = r.read()) != -1) {
        if (first) {
          first = false;
          if (ch == 0xfeff) continue;
        }
        if (ch == '\r') {
          int next = r.read();
          if (next != '\n' && next != -1) r.unread(next);
          ch = '\n';
        }
        if (ch == '\n') {
          String s = line.toString();
          if (!longLine && heading(s)) w.chapter(s);
          else w.add(s + "\n");
          line.setLength(0);
          longLine = false;
        } else {
          line.append((char) ch);
          if (line.length() >= 4096 && !Character.isHighSurrogate(line.charAt(line.length() - 1))) {
            w.add(line.toString());
            line.setLength(0);
            longLine = true;
          }
        }
      }
      if (line.length() > 0) {
        String s = line.toString();
        if (!longLine && heading(s)) w.chapter(s);
        else w.add(s);
      }
    }
  }

  static String path(String base, String href) throws Exception {
    href = href.split("#", 2)[0];
    href = java.net.URLDecoder.decode(href.replace("+", "%2B"), "UTF-8");
    if (href.contains("\\") || href.startsWith("/") || href.contains(":"))
      throw new IOException("非法 EPUB 路径");
    Deque<String> a = new ArrayDeque<>();
    for (String p : (base + href).split("/")) {
      if (p.isEmpty() || p.equals(".")) continue;
      if (p.equals("..")) {
        if (a.isEmpty()) throw new IOException("非法 EPUB 路径");
        a.removeLast();
      } else a.add(p);
    }
    StringBuilder out = new StringBuilder();
    for (String part : a) {
      if (out.length() > 0) out.append("/");
      out.append(part);
    }
    return out.toString();
  }

  static InputStream bounded(ZipFile z, String name, long limit) throws IOException {
    ZipEntry e = z.getEntry(name);
    if (e == null || e.isDirectory() || e.getSize() > limit)
      throw new IOException("EPUB 缺失或过大：" + name);
    return new FilterInputStream(z.getInputStream(e)) {
      long n;

      void add(long k) throws IOException {
        if (k > 0 && (n += k) > limit) throw new IOException("EPUB 展开超限");
      }

      public int read() throws IOException {
        int b = super.read();
        if (b >= 0) add(1);
        return b;
      }

      public int read(byte[] b, int o, int l) throws IOException {
        int k = super.read(b, o, l);
        add(k);
        return k;
      }
    };
  }

  static DocumentBuilderFactory factory() throws Exception {
    DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
    f.setNamespaceAware(true);
    f.setExpandEntityReferences(false);
    return f;
  }

  static Document xml(ZipFile z, String p) throws Exception {
    try (InputStream in = bounded(z, p, 4 * 1024 * 1024)) {
      DocumentBuilder b = factory().newDocumentBuilder();
      b.setEntityResolver((a, c) -> new InputSource(new StringReader("")));
      return b.parse(EpubXml.source(in));
    }
  }

  static String epub(File f, Writer w, String fallback, boolean coverOnly) throws Exception {
    File cleaned = File.createTempFile("epub-clean-", ".zip", f.getParentFile());
    Set<String> dup = new HashSet<>();
    try {
      Set<String> seen = new HashSet<>();
      long expanded = 0;
      int entries = 0;
      byte[] buf = new byte[32768];
      try (ZipInputStream in = new ZipInputStream(new BufferedInputStream(new FileInputStream(f)));
          ZipOutputStream out =
              new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(cleaned)))) {
        ZipEntry e;
        while ((e = in.getNextEntry()) != null) {
          if (++entries > 100000) throw new IOException("EPUB 文件过多");
          String name = e.getName();
          if (name.startsWith("/")
              || name.contains("\\")
              || Arrays.asList(name.split("/")).contains("..")) throw new IOException("非法 ZIP 路径");
          boolean keep = !e.isDirectory() && seen.add(name);
          if (!keep && !e.isDirectory()) dup.add(name);
          if (keep) out.putNextEntry(new ZipEntry(name));
          int n;
          while ((n = in.read(buf)) != -1) {
            expanded += n;
            if (expanded > MAX_EXPANDED) throw new IOException("EPUB 展开超过256 MiB");
            if (keep) out.write(buf, 0, n);
          }
          if (keep) out.closeEntry();
          in.closeEntry();
        }
      }
      return epubClean(cleaned, w, fallback, dup, coverOnly);
    } finally {
      cleaned.delete();
    }
  }

  static void unique(Set<String> dup, String p) throws IOException {
    if (dup.contains(p)) throw new IOException("EPUB 正文/目录路径重复，存在歧义：" + p);
  }

  static class Toc {
    String p, anchor, label, group;

    Toc(String p, String a, String l, String g) {
      this.p = p;
      anchor = a;
      label = l;
      group = g;
    }
  }

  static List<Element> children(Element e, String name) {
    List<Element> out = new ArrayList<>();
    for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling())
      if (n instanceof Element && (name == null || name.equals(n.getLocalName())))
        out.add((Element) n);
    return out;
  }

  static Element child(Element e, String name) {
    List<Element> x = children(e, name);
    return x.isEmpty() ? null : x.get(0);
  }

  static String dirname(String p) {
    return p.contains("/") ? p.substring(0, p.lastIndexOf('/') + 1) : "";
  }

  static void addToc(List<Toc> list, String base, String href, String label, String group)
      throws Exception {
    if (href.isEmpty()) return;
    String[] x = href.split("#", 2);
    String anchor =
        x.length > 1 ? java.net.URLDecoder.decode(x[1].replace("+", "%2B"), "UTF-8") : "";
    list.add(new Toc(path(base, x[0]), anchor, clip(label), clip(group)));
  }

  static void navWalk(Element ol, String base, String group, List<Toc> list) throws Exception {
    for (Element li : children(ol, "li")) {
      Element a = child(li, "a"), span = child(li, "span"), sub = child(li, "ol");
      String label =
          clip(a != null ? a.getTextContent() : span != null ? span.getTextContent() : "");
      String g = sub != null && !label.isEmpty() ? label : group;
      if (a != null) addToc(list, base, a.getAttribute("href"), label, g);
      if (sub != null) navWalk(sub, base, g, list);
    }
  }

  static void ncxWalk(Element node, String base, String group, List<Toc> list) throws Exception {
    for (Element p : children(node, "navPoint")) {
      Element l = child(p, "navLabel"), c = child(p, "content");
      String label = l == null ? "" : clip(l.getTextContent());
      String g = children(p, "navPoint").isEmpty() ? group : label;
      if (c != null) addToc(list, base, c.getAttribute("src"), label, g);
      ncxWalk(p, base, g, list);
    }
  }

  static String epubClean(File f, Writer w, String fallback, Set<String> dup, boolean coverOnly) throws Exception {
    try (ZipFile z = new ZipFile(f)) {
      long sum = 0;
      Enumeration<? extends ZipEntry> en = z.entries();
      while (en.hasMoreElements()) {
        ZipEntry e = en.nextElement();
        String p = e.getName();
        if (p.startsWith("/") || p.contains("\\") || Arrays.asList(p.split("/")).contains(".."))
          throw new IOException("非法 EPUB ZIP 路径");
        if (!e.isDirectory()) {
          if (e.getSize() < 0 || (sum += e.getSize()) > MAX_EXPANDED)
            throw new IOException("EPUB 展开超过256 MiB");
        }
      }
      unique(dup, "META-INF/container.xml");
      Document c = xml(z, "META-INF/container.xml");
      NodeList rs = c.getElementsByTagNameNS("*", "rootfile");
      if (rs.getLength() == 0) throw new IOException("EPUB 缺少 OPF");
      String opf = path("", ((Element) rs.item(0)).getAttribute("full-path"));
      String base = opf.contains("/") ? opf.substring(0, opf.lastIndexOf('/') + 1) : "";
      unique(dup, opf);
      Document doc = xml(z, opf);
      EpubCover.extract(z, doc, base, w.dir);
      if (coverOnly) return fallback;
      NodeList ts = doc.getElementsByTagNameNS("*", "title");
      String title = ts.getLength() > 0 ? clip(ts.item(0).getTextContent()) : fallback;
      if (title.isEmpty()) title = fallback;
      Map<String, String> map = new HashMap<>();
      String nav = null, ncx = null;
      NodeList items = doc.getElementsByTagNameNS("*", "item");
      for (int i = 0; i < items.getLength(); i++) {
        Element e = (Element) items.item(i);
        String media = e.getAttribute("media-type");
        if (media.startsWith("image/")) continue;
        String p = path(base, e.getAttribute("href"));
        if (e.getAttribute("properties").matches(".*(?:^|\\s)nav(?:\\s|$).*")) nav = p;
        if (media.contains("dtbncx")) ncx = p;
        if (media.contains("html") || media.contains("xml")) map.put(e.getAttribute("id"), p);
      }
      List<Toc> toc = new ArrayList<>();
      if (nav != null) {
        unique(dup, nav);
        Document nd = xml(z, nav);
        NodeList ns = nd.getElementsByTagNameNS("*", "nav");
        for (int i = 0; i < ns.getLength(); i++) {
          Element n = (Element) ns.item(i);
          Element ol = child(n, "ol");
          if (ol != null
              && (n.getAttribute("epub:type").contains("toc")
                  || n.getAttribute("role").contains("toc")
                  || ns.getLength() == 1)) {
            navWalk(ol, dirname(nav), "未分卷", toc);
            break;
          }
        }
      }
      if (toc.isEmpty() && ncx != null) {
        unique(dup, ncx);
        Document nd = xml(z, ncx);
        NodeList ns = nd.getElementsByTagNameNS("*", "navMap");
        if (ns.getLength() > 0) ncxWalk((Element) ns.item(0), dirname(ncx), "未分卷", toc);
      }
      NodeList spine = doc.getElementsByTagNameNS("*", "itemref");
      for (int i = 0; i < spine.getLength(); i++) {
        String p = map.get(((Element) spine.item(i)).getAttribute("idref"));
        if (p == null) continue;
        unique(dup, p);
        List<Toc> here = new ArrayList<>();
        for (Toc t : toc) if (p.equals(t.p)) here.add(t);
        Toc initial = here.isEmpty() ? null : here.get(0);
        w.chapter(
            initial == null || initial.label.isEmpty() ? "第 " + (i + 1) + " 章" : initial.label);
        w.group = initial == null ? "未分卷" : initial.group;
        html(z, p, w, here);
      }
      return title;
    }
  }

  static void html(ZipFile z, String p, Writer w, List<Toc> here) throws Exception {
    SAXParserFactory f = SAXParserFactory.newInstance();
    f.setNamespaceAware(true);
    XMLReader x = f.newSAXParser().getXMLReader();
    x.setEntityResolver((a, b) -> new InputSource(new StringReader("")));
    x.setContentHandler(
        new DefaultHandler() {
          boolean body = false, inTitle = false, inHeading = false, inParagraph = false;
          StringBuilder headTitle = new StringBuilder(),
              headingText = new StringBuilder(),
              paragraph = new StringBuilder();
          int skip = 0;

          boolean generic(String title) {
            return title.isEmpty()
                || title.matches("(?i)第\\s*[零〇一二三四五六七八九十百千万两0-9]+\\s*[章回节]|(?:chapter\\s*)?[0-9]+");
          }

          void useLabel(String label) {
            String clean = clip(label.replaceAll("\\s+", " "));
            if (generic(w.title) && !clean.isEmpty() && !generic(clean)) {
              w.title = clean;
              if (w.part > 0) w.chapters.get(w.chapters.size() - w.part).title = clean;
            }
          }

          Set<String> usedAnchors = new HashSet<>();
          String carry = "";

          boolean block(String n) {
            return n.matches("p|div|section|article|h[1-6]|li|blockquote|pre");
          }

          void put(String s) throws SAXException {
            try {
              w.add(s);
            } catch (IOException e) {
              throw new SAXException(e);
            }
          }

          public void startElement(String u, String l, String q, Attributes a) throws SAXException {
            String n = l.isEmpty() ? q : l;
            if (!body && n.equals("title")) inTitle = true;
            if (n.equals("body")) body = true;
            if (body && n.equals("p") && generic(w.title)) {
              inParagraph = true;
              paragraph.setLength(0);
            }
            if (body && n.matches("h[1-6]")) {
              inHeading = true;
              headingText.setLength(0);
            }
            if (body && skip == 0) {
              String id = a.getValue("id");
              if (id == null) id = a.getValue("name");
              if (id != null && usedAnchors.add(id))
                for (Toc t : here)
                  if (id.equals(t.anchor) && !t.label.isEmpty()) {
                    try {
                      if (w.part == 0 && w.buffer.length() == 0) {
                        w.title = t.label;
                      } else w.chapter(t.label);
                      w.group = t.group;
                    } catch (IOException e) {
                      throw new SAXException(e);
                    }
                    break;
                  }
            }
            if (n.equals("script") || n.equals("style")) skip++;
            if (body && skip == 0 && n.equals("br")) put("\n");
          }

          public void endElement(String u, String l, String q) throws SAXException {
            String n = l.isEmpty() ? q : l;
            if (n.equals("title")) inTitle = false;
            if (inParagraph && n.equals("p")) {
              inParagraph = false;
              if (heading(paragraph.toString())) useLabel(paragraph.toString());
            }
            if (inHeading && n.matches("h[1-6]")) {
              inHeading = false;
              useLabel(headingText.toString());
            }
            if (n.equals("body") && here.size() <= 1) useLabel(headTitle.toString());
            if (n.equals("script") || n.equals("style")) skip--;
            if (body && skip == 0 && block(n)) put("\n");
            if (n.equals("body")) body = false;
          }

          public void characters(char[] c, int start, int len) throws SAXException {
            if (inTitle && headTitle.length() < 200)
              headTitle.append(c, start, Math.min(len, 200 - headTitle.length()));
            if (inParagraph && paragraph.length() < 200)
              paragraph.append(c, start, Math.min(len, 200 - paragraph.length()));
            if (inHeading && headingText.length() < 200)
              headingText.append(c, start, Math.min(len, 200 - headingText.length()));
            if (body && skip == 0) {
              String s = carry + new String(c, start, len);
              carry = "";
              if (!s.isEmpty() && Character.isHighSurrogate(s.charAt(s.length() - 1))) {
                carry = s.substring(s.length() - 1);
                s = s.substring(0, s.length() - 1);
              }
              put(s);
            }
          }
        });
    try (InputStream in = bounded(z, p, MAX_EXPANDED)) {
      x.parse(EpubXml.source(in));
    }
  }
}
