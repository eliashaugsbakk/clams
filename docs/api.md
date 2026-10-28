# Clams HTTP API

> [!NOTE]
> This API reference was developed with AI assistance from the Java server
> implementation. The server core was coded manually, while later server
> functionality was developed entirely with AI assistance. Verify this
> reference against the implementation before treating it as a stable
> contract.

The API base URL is the server URL. Requests under `/api` require:

```http
Authorization: Bearer <authorization-token>
```

The unversioned `/api` namespace is the project's version-one API contract.
The authorization header value must use the `Bearer` scheme:
`Authorization: Bearer <api-token>`.
Compatible additions may be made within the `1.x` release line. Existing
endpoints and response fields should not be removed or change meaning without a
major-version decision.

API errors use this JSON shape:

```json
{
  "error": "Bad Request",
  "message": "Field 'title' is required.",
  "status": 400
}
```

Browser-facing routes render the site's HTML error page instead. The public
`/media` routes remain intentionally available without an API token so blog
media can be embedded in web pages.

Mutation payload limits are currently:

- post `title`: required, maximum 200 characters;
- post `content`: required, maximum 1,000,000 characters;
- post `summary`: optional, maximum 1,000 characters;
- project `name`: required, maximum 200 characters;
- project URLs: optional, maximum 2,000 characters;
- project `description`: optional, maximum 10,000 characters.

Invalid payloads return `400 Bad Request`; missing resources return `404 Not
Found`; unsupported media formats return `415 Unsupported Media Type`.

The server can set `site_url` in `~/.config/clams/clams.properties` to the
public origin used in the RSS feed, site footer, and printed post attribution:

```properties
site_url=https://example.com
```

If `site_url` is blank, the server uses the origin of the current request for
these links.

## Posts

### `GET /api/posts`

Returns post metadata, including the immutable numeric `id` and current SEO
`slug`, for authenticated CLI selection and management.

### `GET /api/posts/{id}`

Returns the full post for an authenticated numeric ID. Responses include
`createdAt`, `publishedAt`, and `updatedAt` metadata.

### `POST /api/posts`

Creates a post. JSON body:

```json
{
  "title": "Post title",
  "summary": "Short summary",
  "content": "Markdown content",
  "isPublished": true,
  "publishedAt": "2024-05-14T18:30:00Z"
}
```

`publishedAt` is optional and must be an ISO-8601 timestamp when provided. For
a new published post without `publishedAt`, the server uses the current time.
When updating a published post, omitting it preserves the existing publication
timestamp. Unpublishing clears the stored publication timestamp.

Returns `201 Created` with the immutable post ID and generated slug:

```json
{
  "id": 42,
  "slug": "post-title"
}
```

### `PUT /api/posts/{id}`

Updates a post selected by immutable numeric ID. The slug is generated when
the post is created and is not used as the technical identity.

Returns `204 No Content` when the post exists and is updated.

### `DELETE /api/posts/{id}`

Deletes a post selected by immutable numeric ID.

Public post URLs use the format `/posts/{id}/{slug}`. The ID resolves the post;
the slug is a readable, SEO-oriented URL component. If the slug is stale but
the ID exists, the server redirects to the current canonical URL. Slug-only
post URLs are not supported.

## Projects

### `GET /api/projects`

Returns all projects, including their numeric IDs and `displayOrder`, sorted by
`displayOrder` ascending and then ID ascending.

### `POST /api/projects`

Creates a project. JSON fields are `name`, `readMoreUrl`, `gitUrl`,
`gitHubUrl`, `description`, and optional `displayOrder`. Lower display order
values appear first. If omitted, a new project is appended after existing
projects.
`displayOrder` must be zero or greater.

Returns `201 Created` with an empty response body. `name` is required; the
other fields are optional.

### `PUT /api/projects/{id}`

Updates a project using the same fields as creation. Omitting `displayOrder`
preserves the current order.

Returns `204 No Content` when the project exists and is updated.

### `DELETE /api/projects/{id}`

Deletes a project.

Returns `204 No Content` when the project exists and is deleted.

## Media

### `POST /api/media`

Uploads a JPEG or MP4 using a multipart form field named `image`. JPEG files
must be no larger than 3840 pixels per dimension and 20 MiB; files over 5 MiB
return an `X-Clams-Warning` header recommending compression. MP4 files are
limited to 250 MiB. The server verifies the MP4 container signature but does
not inspect or restrict its codec. Requests larger than 252 MiB are rejected
with `413 Payload Too Large`; configure Nginx to allow at least this request
size.

Successful response (`201`):

```json
{
  "uuid": "generated-media-uuid",
  "url": "/media/generated-media-uuid",
  "originalFilename": "diagram.jpeg",
  "contentType": "image/jpeg",
  "timeUploaded": "2026-09-10T12:18:25Z"
}
```

The upload response includes the public browser URL and the metadata stored for
the media. `contentType` is set by the server based on the detected format.

### `GET /api/media`

Returns media metadata for authenticated overview and reuse.

### `DELETE /api/media/{uuid}`

Deletes media metadata and the stored file when it is not referenced by any
stored post. The server returns `409 Conflict` when deletion would leave a post
with a broken media reference.

Returns `204 No Content` when the image exists and is deleted.

### `GET /media/{uuid}`

Returns the stored media without requiring an API token. MP4 responses support
HTTP byte ranges for seeking. The Markdown renderer permits sanitized
`<figure>` and `<figcaption>` markup for visible media captions. Use HTML for
the image inside a raw HTML figure block; Markdown image syntax inside that
block is not parsed as Markdown. Keep image `alt` text separate from the
visible caption.

```html
<figure>
  <video controls playsinline width="640" height="360">
    <source src="clip.mp4" type="video/mp4">
    Your browser does not support embedded video.
  </video>
  <figcaption>A short description of the video.</figcaption>
</figure>

<figure>
  <img src="diagram.jpeg" alt="A diagram showing the system">
  <figcaption>How the system components connect.</figcaption>
</figure>
```

The CLI replaces local media filenames with their uploaded public URLs. The
server normalizes video `preload` to `metadata`; this asks the browser to fetch
metadata but is only a hint, not a guarantee of how much data it will request.
Explicit video dimensions reserve the intended aspect ratio before playback.
Browser playback still depends on the visitor's support for the MP4's codec.

## RSS

### `GET /rss.xml`

Returns a public RSS 2.0 summary feed containing only published posts. Each
item includes the title, summary, publication date, and a link to the full
post on the website. Full post content is intentionally not included.

The response uses `Content-Type: application/rss+xml` and
`Cache-Control: public, max-age=900`. When `site_url` is not configured, the
server derives absolute links from the request URL.
