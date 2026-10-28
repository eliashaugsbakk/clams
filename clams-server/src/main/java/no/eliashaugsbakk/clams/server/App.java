package no.eliashaugsbakk.clams.server;

import com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException;
import com.fasterxml.jackson.databind.SerializationFeature;
import io.javalin.Javalin;
import io.javalin.http.BadRequestResponse;
import io.javalin.http.ConflictResponse;
import io.javalin.http.NotFoundResponse;
import io.javalin.json.JavalinJackson;
import io.javalin.rendering.template.JavalinPebble;
import no.eliashaugsbakk.clams.server.config.AppContext;
import no.eliashaugsbakk.clams.server.config.AppRoutes;
import no.eliashaugsbakk.clams.server.utils.ErrorResponses;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class App {
  private static final Logger log = LoggerFactory.getLogger(App.class);

  void main() {
    // Initialize dependencies
    AppContext context = new AppContext();

    try {
      Javalin.create(config -> {
        config.staticFiles.add(staticFiles -> {
          staticFiles.hostedPath = "/";
          staticFiles.directory = "/public";
        });
        config.fileRenderer(new JavalinPebble());
        config.jsonMapper(new JavalinJackson().updateMapper(mapper ->
            mapper.findAndRegisterModules().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)));

        // BEGIN LLM EDIT: Use one content-aware error response policy for all common statuses.
        config.routes.error(400, ctx -> ErrorResponses.render(ctx, 400,
            "The request could not be understood.", context.getSiteUrl()));
        config.routes.error(401, ctx -> ErrorResponses.render(ctx, 401,
            "Authentication is required.", context.getSiteUrl()));
        config.routes.error(403, ctx -> ErrorResponses.render(ctx, 403,
            "You are not allowed to access this resource.", context.getSiteUrl()));
        config.routes.error(404, ctx -> ErrorResponses.render(ctx, 404,
            "The requested resource was not found.", context.getSiteUrl()));
        config.routes.error(409, ctx -> ErrorResponses.render(ctx, 409,
            "The request conflicts with existing data.", context.getSiteUrl()));
        config.routes.error(415, ctx -> ErrorResponses.render(ctx, 415,
            "The request media type is not supported.", context.getSiteUrl()));
        config.routes.error(413, ctx -> ErrorResponses.render(ctx, 413,
            "The request payload is too large.", context.getSiteUrl()));
        config.routes.error(500, ctx -> ErrorResponses.render(ctx, 500,
            "An unexpected server error occurred.", context.getSiteUrl()));
        // END LLM EDIT

        config.routes.exception(UnrecognizedPropertyException.class,
            (e, ctx) -> ErrorResponses.render(ctx, 400,
                "Unrecognized property: '" + e.getPropertyName() + "'", context.getSiteUrl()));

        // BEGIN LLM EDIT: Normalize validation and conflict exceptions through the shared responder.
        config.routes.exception(BadRequestResponse.class,
            (e, ctx) -> ErrorResponses.render(ctx, 400, e.getMessage(), context.getSiteUrl()));
        config.routes.exception(ConflictResponse.class,
            (e, ctx) -> ErrorResponses.render(ctx, 409, e.getMessage(), context.getSiteUrl()));
        config.routes.exception(NotFoundResponse.class,
            (e, ctx) -> ErrorResponses.render(ctx, 404, e.getMessage(), context.getSiteUrl()));
        // END LLM EDIT

        config.routes.exception(Exception.class, (e, ctx) -> {
          log.error("Unhandled error on {} {}", ctx.method(), ctx.path(), e);
          ErrorResponses.render(ctx, 500, "An unexpected server error occurred.",
              context.getSiteUrl());
        });

        config.routes.apiBuilder(new AppRoutes(context));
        config.events.serverStopped(context::close);
      }).start(7070);


    } catch (Exception e) {
      context.close();
      log.error("Unexpected error", e);
      throw e;
    }
  }
}
