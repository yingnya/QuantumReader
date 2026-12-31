package com.quantstrato.linkdirect;

import java.io.*;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.util.regex.Pattern;
import org.xml.sax.InputSource;

/**
 * Only the document element reaches the platform parser. Android's SAX and DOM factories do not
 * consistently implement the external-entity feature switches.
 */
final class EpubXml {
  private static final Pattern SIMPLE_DOCTYPE =
      Pattern.compile(
          "<!DOCTYPE\\s+[\\w:.-]+(?:\\s+(?:PUBLIC\\s+(?:\"[^\"]*\"|'[^']*')\\s+|SYSTEM\\s+)(?:\"[^\"]*\"|'[^']*'))?\\s*>");

  private EpubXml() {}

  static InputSource source(InputStream stream) throws IOException {
    BufferedInputStream input = new BufferedInputStream(stream);
    input.mark(4);
    int first = input.read(), second = input.read();
    input.reset();
    String encoding = "UTF-8";
    if (first == 0xfe && second == 0xff || first == 0xff && second == 0xfe) encoding = "UTF-16";
    else if (first == 0) encoding = "UTF-16BE";
    else if (second == 0) encoding = "UTF-16LE";
    BufferedReader reader =
        new BufferedReader(
            new InputStreamReader(
                input,
                Charset.forName(encoding).newDecoder().onMalformedInput(CodingErrorAction.REPORT)));
    // Consume declarations without fetching a DTD. Reject internal subsets even
    // on devices whose XML parser ignores EntityResolver.
    int remaining = 65536;
    while (remaining > 0) {
      reader.mark(2);
      int ch = reader.read();
      remaining--;
      if (ch == 0xfeff || ch == ' ' || ch == '\t' || ch == '\n' || ch == '\r') continue;
      if (ch != '<') throw new IOException("EPUB XML 开头无效");
      int next = reader.read();
      if (next != '?' && next != '!') {
        reader.reset();
        return new InputSource(reader);
      }
      StringBuilder tag = new StringBuilder("<").append((char) next);
      String end = next == '?' ? "?>" : ">";
      while (remaining-- > 0) {
        int c = reader.read();
        if (c < 0) throw new IOException("EPUB XML 声明不完整");
        tag.append((char) c);
        if (tag.length() == 4 && tag.toString().equals("<!--")) end = "-->";
        int pos = tag.length() - end.length();
        if (c == '>' && pos >= 0 && tag.substring(pos).equals(end)) break;
      }
      if (end.equals(">") && !SIMPLE_DOCTYPE.matcher(tag).matches())
        throw new IOException("EPUB 含不支持的实体或文档声明");
    }
    throw new IOException("EPUB XML 声明过长");
  }
}
