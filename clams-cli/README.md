# clams-cli

> [!NOTE]
> The Rust client in this directory was developed entirely with AI assistance.
> The Java server core was coded manually, while later server functionality
> was also developed with AI assistance. Read and understand the client and
> server code before using them against production systems or content. Take
> appropriate precautions, test changes safely, and keep backups.

`clams-cli` is a Linux-oriented Rust command-line client for the Clams CMS.
It uploads and edits blog posts, manages projects, and lists reusable media.

## Build and configure

Build the release binary:

```sh
cargo build --release
```

On first use, the CLI automatically creates its configuration directory and
prompts for the server URL and API token:

```sh
clams-cli
```

The configuration is stored at:

```text
~/.config/clams-cli/config.toml
```

Update it interactively at any time:

```sh
clams-cli config
```

The command saves new values before testing the connection. If the test fails,
it keeps the saved values and lets you retry the prompts or leave them as-is.
Advanced users may also edit the file manually:

```toml
server_url = "https://example.com"
auth_token = "the-server-authorization-token"
```

The token is sent as an `Authorization: Bearer ...` header for authenticated
API calls. Keep the file private because it contains the API token.

## Commands

```sh
clams-cli ./content/my-post
clams-cli blog upload ./content/my-post
clams-cli blog edit 12 ./content/my-post
clams-cli blog delete 12
clams-cli project add
clams-cli project edit 12
clams-cli project remove 12
clams-cli media
clams-cli media upload ./content/diagram.jpeg
clams-cli media upload ./content/clip.mp4
clams-cli media upload-dir ./content/media/
clams-cli config
```

A blog directory must contain exactly one `.md` file and may contain `.jpeg`
images and `.mp4` videos. JPEGs are validated against the server's 3840-pixel
per-dimension and 20 MiB limits; MP4 files are limited to 250 MiB. Media files are
uploaded individually, and their filename references are replaced in the
Markdown (including raw HTML media attributes) with public `/media/<uuid>`
URLs. After all media uploads succeed, the CLI writes the updated Markdown
locally. If an upload fails partway through, earlier files may already be on the
server while the Markdown remains unchanged.

Media files still present in the blog directory are uploaded again on each
post upload or edit, even if their Markdown references already contain
`/media/<uuid>` URLs. To edit a post without re-uploading its media, keep those
URLs and remove the already-uploaded files from the directory.

When editing an existing post, the CLI fetches its current publication
timestamp and uses it as the default; entering a different ISO-8601 timestamp
changes the public publication date.

The `images` command remains as an alias for `media`.

Running `clams-cli` without arguments provides the common operations through an
interactive menu organized into Blog posts, Projects, Media, and
Configuration sections. Project edit and removal show a list of projects and
let you select one by name instead of requiring you to look up its numeric ID.
The Media section can upload a standalone file or list existing media.
`media upload-dir` validates every supported non-recursive media file in a
directory before uploading any of them, then uploads them sequentially and
reports each result. A network failure stops the batch and reports the files
already uploaded.
`-h` and `--help` show the command reference.

## Source layout

- `main.rs` defines the hybrid positional/subcommand interface.
- `config.rs` loads and updates the Linux XDG configuration.
- `client.rs` contains authenticated HTTP and API data types.
- `file_io.rs` validates and discovers blog package files.
- `blog.rs` implements post upload, edit, and deletion.
- `projects.rs` implements interactive project CRUD.

The server exposes public media retrieval at `/media/{uuid}`. Mutations and
metadata listing remain under authenticated `/api` routes. Post listing and
retrieval are also available under `/api/posts` and `/api/posts/{id}`. Public
post URLs use `/posts/{id}/{slug}`; the numeric ID is the stable identity and
the slug is the readable SEO component.
The complete endpoint and payload reference is in [`docs/api.md`](../docs/api.md).
