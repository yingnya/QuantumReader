package com.quantstrato.linkdirect;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.ZipFile;
import org.w3c.dom.*;

/** Resolve only book-local artwork. A cover page may wrap a raster image in XHTML or SVG. */
final class EpubCover {
  static final String FILE = "cover.img";
  private static final int MAX_BYTES = 16 * 1024 * 1024;

  private EpubCover() {}

  static void extract(ZipFile zip, Document opf, String base, File dir) {
    Set<String> declared = new LinkedHashSet<>();
    Set<String> legacy = new LinkedHashSet<>();
    Set<String> inferred = new LinkedHashSet<>();
    Set<String> ids = new HashSet<>();
    Set<String> pages = new HashSet<>();
    NodeList metas = opf.getElementsByTagNameNS("*", "meta");
    for (int i = 0; i < metas.getLength(); i++) {
      Element meta = (Element) metas.item(i);
      if ("cover".equalsIgnoreCase(meta.getAttribute("name"))) {
        String id = meta.getAttribute("content").trim();
        if (!id.isEmpty()) ids.add(id);
      }
    }
    NodeList items = opf.getElementsByTagNameNS("*", "item");
    for (int i = 0; i < items.getLength(); i++) {
      Element item = (Element) items.item(i);
      String href = item.getAttribute("href");
      String id = item.getAttribute("id");
      String media = item.getAttribute("media-type").toLowerCase(Locale.ROOT);
      if (media.contains("html") || media.equals("image/svg+xml")) pages.add(href);
      if (Arrays.asList(item.getAttribute("properties").trim().split("\\s+"))
          .contains("cover-image")) declared.add(href);
      if (ids.contains(id)) legacy.add(href);
      String name = href.substring(href.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
      if (id.matches("(?i)cover([-_]?image)?")
          || name.matches("(cover([-_]?image)?|frontcover|封面)\\.(jpe?g|png|webp|gif|svg|x?html?)"))
        inferred.add(href);
    }
    NodeList refs = opf.getElementsByTagNameNS("*", "reference");
    for (int i = 0; i < refs.getLength(); i++) {
      Element ref = (Element) refs.item(i);
      if ("cover".equalsIgnoreCase(ref.getAttribute("type"))) legacy.add(ref.getAttribute("href"));
    }
    declared.addAll(legacy);
    declared.addAll(inferred);
    File target = new File(dir, FILE);
    int attempts = 0;
    for (String href : declared) {
      if (++attempts > 8) break;
      try {
        String path = BookStore.path(base, href);
        if (pages.contains(href) || path.matches("(?i).*\\.(x?html?|svg|xml)")) {
          for (String image : pageImages(zip, path)) {
            if (copyRaster(zip, image, target)) return;
          }
        } else if (copyRaster(zip, path, target)) return;
      } catch (Exception ignored) {
        // Invalid artwork is optional. Keep trying other explicit cover references.
      }
      target.delete();
    }
  }

  private static boolean copyRaster(ZipFile zip, String path, File target) {
    try (BufferedInputStream in =
        new BufferedInputStream(BookStore.bounded(zip, path, MAX_BYTES))) {
      byte[] header = new byte[12];
      in.mark(header.length);
      new DataInputStream(in).readFully(header);
      String tag = new String(header, StandardCharsets.US_ASCII);
      boolean image =
          (header[0] & 255) == 255 && (header[1] & 255) == 216
              || (header[0] & 255) == 137 && tag.substring(1, 4).equals("PNG")
              || tag.startsWith("GIF87a")
              || tag.startsWith("GIF89a")
              || tag.startsWith("RIFF") && tag.endsWith("WEBP");
      if (!image) return false;
      in.reset();
      try (OutputStream out = new BufferedOutputStream(new FileOutputStream(target))) {
        byte[] buffer = new byte[16384];
        int n;
        while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
      }
      return true;
    } catch (IOException e) {
      target.delete();
      return false;
    }
  }

  private static List<String> pageImages(ZipFile zip, String page) throws Exception {
    List<String> paths = new ArrayList<>();
    Document doc = BookStore.xml(zip, page);
    NodeList nodes = doc.getElementsByTagNameNS("*", "*");
    for (int i = 0; i < nodes.getLength() && paths.size() < 8; i++) {
      Element node = (Element) nodes.item(i);
      String href;
      if ("img".equals(node.getLocalName())) {
        href = node.getAttribute("src");
      } else if ("image".equals(node.getLocalName())) {
        href = node.getAttribute("href");
        if (href.isEmpty()) href = node.getAttributeNS("http://www.w3.org/1999/xlink", "href");
      } else continue;
      if (!href.isEmpty())
        try {
          paths.add(BookStore.path(BookStore.dirname(page), href));
        } catch (Exception ignored) {
        }
    }
    return paths;
  }
}
