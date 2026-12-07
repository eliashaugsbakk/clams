package no.eliashaugsbakk.clams.server.utils;

import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.safety.Safelist;

public class MarkdownConverter {
  private static final Safelist POST_HTML_SAFELIST = Safelist.relaxed()
      .addTags("figure", "figcaption", "video", "source", "track")
      .addAttributes("video", "src", "controls", "preload", "poster", "width", "height",
          "playsinline", "muted", "loop")
      .addAttributes("source", "src", "type")
      .addAttributes("track", "kind", "src", "srclang", "label", "default")
      .addProtocols("video", "src", "http", "https")
      .addProtocols("video", "poster", "http", "https")
      .addProtocols("source", "src", "http", "https")
      .addProtocols("track", "src", "http", "https")
      .preserveRelativeLinks(true);

  public static String convertToHtml(String markdown) {
    Parser parser = Parser.builder().build();
    HtmlRenderer renderer = HtmlRenderer.builder().escapeHtml(false).build();

    Node document = parser.parse(markdown);
    String sanitizedHtml = Jsoup.clean(renderer.render(document), POST_HTML_SAFELIST);
    Document sanitizedDocument = Jsoup.parseBodyFragment(sanitizedHtml);
    sanitizedDocument.outputSettings().prettyPrint(false);
    sanitizedDocument.select("video").attr("preload", "metadata");
    return sanitizedDocument.body().html();
  }
}
