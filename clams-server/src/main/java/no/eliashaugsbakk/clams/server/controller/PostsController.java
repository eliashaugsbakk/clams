package no.eliashaugsbakk.clams.server.controller;

import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import no.eliashaugsbakk.clams.server.model.Post;
import no.eliashaugsbakk.clams.server.model.PostMetaData;
import no.eliashaugsbakk.clams.server.repository.PostsRepo;
import no.eliashaugsbakk.clams.server.repository.PostsRepoSqlite;
import no.eliashaugsbakk.clams.server.repository.SqliteManager;
import no.eliashaugsbakk.clams.server.service.PostsSearchService;
import no.eliashaugsbakk.clams.server.utils.MarkdownConverter;
import no.eliashaugsbakk.clams.server.utils.TemplateData;

// BEGIN LLM EDIT: Documented the new authenticated post read handlers.


/**
 * Public and API post retrieval controller.
 *
 * <p>Disclaimer: The following changes were written by an LLM: authenticated handlers now return
 * post metadata and full posts by numeric ID, and public routes use ID-plus-slug URLs.</p>
 */
// END LLM EDIT
public class PostsController {
  private static final ZoneId OSLO_ZONE = ZoneId.of("Europe/Oslo");
  private static final DateTimeFormatter DATE_FORMATTER =
      DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.forLanguageTag("nb"));

  private final PostsRepo postsRepo;
  private final PostsSearchService postsSearchService;
  private final String siteUrl;


  public record PostItem(long id, String title, String slug, String summary, String formattedDate,
                         int year) {
  }

  public PostsController(SqliteManager sqliteManager, String siteUrl) {
    this.postsRepo = new PostsRepoSqlite(sqliteManager);
    this.postsSearchService = new PostsSearchService(postsRepo);
    this.siteUrl = siteUrl;
  }

  // BEGIN LLM EDIT: Added authenticated post metadata retrieval for CLI selection workflows.
  public void handleGetPostsApi(Context ctx) {
    ctx.json(postsRepo.listPostsMetaData());
  }
  // END LLM EDIT

  // BEGIN LLM EDIT: Added authenticated full-post retrieval and stable API not-found responses.
  public void handleGetPostApi(Context ctx) {
    postsRepo.getPost(parseId(ctx)).ifPresentOrElse(ctx::json, () -> ctx.status(404)
        .json(Map.of("error", "Not Found", "message", "Post not found.", "status", 404)));
  }
  // END LLM EDIT

  public void handleGetPost(Context ctx) {
    long id = parseId(ctx);
    var postOpt = postsRepo.getPost(id);

    if (postOpt.isEmpty()) {
      ctx.status(404);
      return;
    }

    Post post = postOpt.get();

    if (!post.isPublished()) {
      ctx.status(404);
      return;
    }

    if (!ctx.pathParam("slug").equals(post.slug())) {
      ctx.redirect("/posts/" + post.id() + "/" + post.slug(), HttpStatus.MOVED_PERMANENTLY);
      return;
    }

    String formattedDate = post.publishedAt().atZone(OSLO_ZONE).format(DATE_FORMATTER);

    ctx.render("templates/post.html",
        TemplateData.withSiteUrl(ctx, siteUrl,
            Map.of("page_title", post.title() + " -- Elias Haugsbakk", "page_css", "post",
                "published_date", formattedDate, "author", "av Elias Haugsbakk", "content",
                MarkdownConverter.convertToHtml(post.content()), "back_to_index",
                "<a href=\"/posts/\">tilbake til alle innlegg</a>")));
  }

  public void handleGetPosts(Context ctx) {
    String searchTerm = ctx.queryParam("search");
    if (searchTerm != null) {
      handleSearch(ctx, searchTerm);
    } else {
      handlePostsIndex(ctx);
    }
  }

  private void handlePostsIndex(Context ctx) {
    List<PostMetaData> allPosts =
        postsRepo.listPostsMetaData().stream().filter(PostMetaData::isPublished)
            .filter(post -> post.publishedAt() != null).toList();

    Map<Integer, List<PostMetaData>> postsByYear = groupPostsByYear(allPosts);

    Map<Integer, List<PostItem>> postItemsByYear = postsByYear.entrySet().stream().collect(
        Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().stream().map(
            post -> new PostItem(post.id(), post.title(), post.slug(),
                post.summary() != null ? post.summary() : "",
                post.publishedAt().atZone(OSLO_ZONE).format(DATE_FORMATTER),
                post.publishedAt().atZone(OSLO_ZONE).getYear())).toList()));

    ctx.render("templates/posts.html",
        TemplateData.withSiteUrl(ctx, siteUrl,
            Map.of("page_title", "Blog", "page_css", "posts", "posts_by_year", postItemsByYear,
                "search_value", "")));
  }

  private void handleSearch(Context ctx, String searchTerm) {
    String query = searchTerm.trim();
    List<PostMetaData> results =
        query.isEmpty() ? List.of() : postsSearchService.searchPosts(query);

    List<PostItem> resultItems = results.stream().filter(PostMetaData::isPublished)
        .filter(post -> post.publishedAt() != null).map(
            post -> new PostItem(post.id(), post.title(), post.slug(),
                post.summary() != null ? post.summary() : "",
                post.publishedAt().atZone(OSLO_ZONE).format(DATE_FORMATTER),
                post.publishedAt().atZone(OSLO_ZONE).getYear())).toList();

    ctx.render("templates/posts-search.html",
        TemplateData.withSiteUrl(ctx, siteUrl,
            Map.of("page_title", "Search Results -- Elias Haugsbakk", "page_css", "posts",
                "search_term", query, "results", resultItems, "results_count",
                resultItems.size())));
  }

  private long parseId(Context ctx) {
    try {
      return Long.parseLong(ctx.pathParam("id"));
    } catch (NumberFormatException e) {
      throw new io.javalin.http.BadRequestResponse("Invalid post ID format");
    }
  }

  private Map<Integer, List<PostMetaData>> groupPostsByYear(List<PostMetaData> posts) {
    Map<Integer, List<PostMetaData>> unsortedGroups = posts.stream().collect(
        Collectors.groupingBy(post -> post.publishedAt().atZone(OSLO_ZONE).getYear(),
            Collectors.toList()));

    Map<Integer, List<PostMetaData>> sortedGroups = new TreeMap<>(Comparator.reverseOrder());
    sortedGroups.putAll(unsortedGroups);

    return sortedGroups;
  }
}
