package no.eliashaugsbakk.clams.server.config;

import java.nio.file.Path;
import no.eliashaugsbakk.clams.server.controller.PostsController;
import no.eliashaugsbakk.clams.server.controller.MediaController;
import no.eliashaugsbakk.clams.server.controller.PostController;
import no.eliashaugsbakk.clams.server.controller.ProjectController;
import no.eliashaugsbakk.clams.server.controller.RssController;
import no.eliashaugsbakk.clams.server.repository.PostsRepo;
import no.eliashaugsbakk.clams.server.repository.PostsRepoSqlite;
import no.eliashaugsbakk.clams.server.repository.MediaRepo;
import no.eliashaugsbakk.clams.server.repository.MediaRepoSqlite;
import no.eliashaugsbakk.clams.server.repository.ProjectsRepo;
import no.eliashaugsbakk.clams.server.repository.ProjectsRepoSqlite;
import no.eliashaugsbakk.clams.server.repository.SqliteManager;
import no.eliashaugsbakk.clams.server.service.AuthService;
import no.eliashaugsbakk.clams.server.service.PageCache;
import no.eliashaugsbakk.clams.server.service.SlugService;

public class AppContext implements AutoCloseable {
  private final SqliteManager dbManager;
  private final PostsController postsController;
  private final MediaController mediaController;
  private final PostController postController;
  private final ProjectController projectController;
  private final AuthService authService;
  private final PageCache pageCache;
  private final RssController rssController;
  private final String siteUrl;

  public AppContext() {
    AppConfig appConfig = new AppConfig();
    appConfig.loadConfig();
    this.siteUrl = appConfig.getSiteUrl();
    String dbUrl = Path.of(appConfig.getStorageLocation()).resolve("clams.db").toString();

    this.dbManager = new SqliteManager(dbUrl);
    this.dbManager.init();

    PostsRepo postsRepo = new PostsRepoSqlite(dbManager);
    MediaRepo mediaRepo = new MediaRepoSqlite(dbManager);
    ProjectsRepo projectsRepo = new ProjectsRepoSqlite(dbManager);
    SlugService slugService = new SlugService(postsRepo);

    this.postsController = new PostsController(dbManager, siteUrl);
    // BEGIN LLM EDIT: Wire the public summary RSS controller to the post repository and site URL.
    this.rssController = new RssController(postsRepo, siteUrl);
    // END LLM EDIT
    this.mediaController = new MediaController(mediaRepo, postsRepo, appConfig);
    this.projectController = new ProjectController(projectsRepo, siteUrl);
    this.postController = new PostController(postsRepo, slugService);
    this.authService = new AuthService(appConfig);
    this.pageCache = new PageCache(15);
  }

  public PostsController getPostsController() { return postsController; }
  public MediaController getMediaController() { return mediaController; }
  public ProjectController getProjectsController() { return projectController; }
  public PostController getPostController() { return postController; }
  public AuthService getAuthService() { return authService; }
  public PageCache pageCache() { return pageCache; }
  public RssController getRssController() { return rssController; }
  public String getSiteUrl() { return siteUrl; }

  @Override
  public void close() {
    if (dbManager != null) {
      dbManager.close();
    }
  }
}
