package no.eliashaugsbakk.clams.server.utils;

import io.javalin.http.Context;
import java.net.URI;
import java.util.HashMap;
import java.util.Map;

public final class TemplateData {
  private TemplateData() {
  }

  public static Map<String, Object> withSiteUrl(
      Context ctx, String configuredSiteUrl, Map<String, Object> model) {
    Map<String, Object> templateData = new HashMap<>(model);
    String siteUrl = configuredSiteUrl == null ? "" : configuredSiteUrl.trim();
    if (siteUrl.isBlank()) {
      URI requestUri = URI.create(ctx.url());
      siteUrl = requestUri.getScheme() + "://" + requestUri.getRawAuthority();
    }
    siteUrl = siteUrl.replaceAll("/+$", "");
    templateData.put("site_url", siteUrl);
    templateData.put("site_url_display", siteUrl.replaceFirst("^https?://", ""));
    return templateData;
  }
}
