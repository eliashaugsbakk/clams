//! Authenticated HTTP client for the Clams server API.
//!
//! Disclaimer: Written by an LLM. This file implements authenticated blocking HTTP,
//! JSON API calls, multipart media uploads, and response models for the CLI.

use crate::config::Config;
use crate::media_format::MediaFormat;
use reqwest::blocking::{Client, multipart};
use serde::{Deserialize, Serialize, de::DeserializeOwned};
use std::{fs::File, path::Path};

// BEGIN LLM EDIT: Preserve structured API error messages in CLI failures.
#[derive(Debug, Deserialize)]
struct ApiError {
    message: Option<String>,
}
// END LLM EDIT

#[derive(Debug, Deserialize)]
pub struct MediaResponse {
    pub uuid: String,
    #[serde(rename = "originalFilename")]
    pub original_filename: Option<String>,
    #[serde(rename = "contentType")]
    pub content_type: Option<String>,
    #[serde(rename = "timeUploaded")]
    pub time_uploaded: Option<String>,
}

#[derive(Debug, Deserialize)]
pub struct UploadResponse {
    pub uuid: String,
    pub url: String,
    #[serde(rename = "originalFilename")]
    pub original_filename: String,
    #[serde(rename = "contentType")]
    pub content_type: Option<String>,
    #[serde(rename = "timeUploaded")]
    pub time_uploaded: String,
    pub warning: Option<String>,
}

#[derive(Debug, Serialize, Deserialize, Clone)]
pub struct Project {
    pub id: Option<i64>,
    pub name: Option<String>,
    #[serde(rename = "readMoreUrl")]
    pub read_more_url: Option<String>,
    #[serde(rename = "gitUrl")]
    pub git_url: Option<String>,
    #[serde(rename = "gitHubUrl")]
    pub github_url: Option<String>,
    pub description: Option<String>,
    #[serde(rename = "displayOrder")]
    pub display_order: Option<i32>,
}

#[derive(Debug, Serialize)]
pub struct PostPayload {
    pub title: String,
    pub summary: String,
    pub content: String,
    #[serde(rename = "isPublished")]
    pub is_published: bool,
    #[serde(rename = "publishedAt")]
    pub published_at: Option<String>,
}

// BEGIN LLM EDIT: Model authenticated post retrieval for preserving editable publication dates.
/**
 * Authenticated post response used by the CLI edit workflow.
 *
 * Disclaimer: This response model was written by an LLM to support editable publication dates.
 */
// END LLM EDIT
#[derive(Debug, Deserialize)]
pub struct PostResponse {
    #[serde(rename = "publishedAt")]
    pub published_at: Option<String>,
}

#[derive(Debug, Deserialize)]
pub struct CreatedPost {
    pub id: i64,
    pub slug: String,
}

pub struct ApiClient {
    base_url: String,
    http: Client,
    token: String,
}

impl ApiClient {
    pub fn new(config: &Config) -> Result<Self, Box<dyn std::error::Error>> {
        Ok(Self {
            base_url: config.server_url.trim_end_matches('/').to_string(),
            http: Client::builder().build()?,
            token: config.auth_token.clone(),
        })
    }

    fn request(
        &self,
        request: reqwest::blocking::RequestBuilder,
    ) -> reqwest::blocking::RequestBuilder {
        request.bearer_auth(&self.token)
    }

    fn json<T: DeserializeOwned>(
        &self,
        response: reqwest::blocking::Response,
    ) -> Result<T, Box<dyn std::error::Error>> {
        let response = Self::ensure_success(response)?;
        Ok(response.json()?)
    }

    // BEGIN LLM EDIT: Report the server status, endpoint, and response message instead of
    // returning reqwest's generic status error.
    fn ensure_success(
        response: reqwest::blocking::Response,
    ) -> Result<reqwest::blocking::Response, Box<dyn std::error::Error>> {
        if response.status().is_success() {
            return Ok(response);
        }

        let status = response.status();
        let url = response.url().clone();
        let body = response.text().unwrap_or_default();
        let message = serde_json::from_str::<ApiError>(&body)
            .ok()
            .and_then(|error| error.message)
            .filter(|message| !message.trim().is_empty())
            .unwrap_or_else(|| {
                let body = body.trim();
                if body.is_empty() {
                    "The server did not provide an error message.".to_string()
                } else {
                    body.to_string()
                }
            });

        Err(format!("API request failed ({status}) at {url}: {message}").into())
    }
    // END LLM EDIT

    pub fn test_connection(&self) -> Result<(), Box<dyn std::error::Error>> {
        let response = self
            .request(self.http.get(format!("{}/api/media", self.base_url)))
            .send()?;
        Self::ensure_success(response)?;
        Ok(())
    }

    pub fn upload_media(&self, path: &Path) -> Result<UploadResponse, Box<dyn std::error::Error>> {
        let format = MediaFormat::from_path(path).ok_or("Unsupported media format")?;
        let file = File::open(path)?;
        let file_size = file.metadata()?.len();
        let part = multipart::Part::reader_with_length(file, file_size)
            .file_name(
                path.file_name()
                    .ok_or("Media file has no filename")?
                    .to_string_lossy()
                    .to_string(),
            )
            .mime_str(format.mime_type())?;
        let form = multipart::Form::new().part("image", part);
        let response = self
            .request(
                self.http
                    .post(format!("{}/api/media", self.base_url))
                    .multipart(form),
            )
            .send()?;
        let warning = response
            .headers()
            .get("X-Clams-Warning")
            .and_then(|value| value.to_str().ok())
            .map(str::to_owned);
        let mut upload: UploadResponse = self.json(response)?;
        upload.warning = warning;
        Ok(upload)
    }

    pub fn list_media(&self) -> Result<Vec<MediaResponse>, Box<dyn std::error::Error>> {
        let response = self
            .request(self.http.get(format!("{}/api/media", self.base_url)))
            .send()?;
        self.json(response)
    }

    pub fn delete_media(&self, uuid: &str) -> Result<(), Box<dyn std::error::Error>> {
        let response = self
            .request(
                self.http
                    .delete(format!("{}/api/media/{uuid}", self.base_url)),
            )
            .send()?;
        Self::ensure_success(response)?;
        Ok(())
    }

    pub fn create_post(
        &self,
        payload: &PostPayload,
    ) -> Result<CreatedPost, Box<dyn std::error::Error>> {
        let response = self
            .request(
                self.http
                    .post(format!("{}/api/posts", self.base_url))
                    .json(payload),
            )
            .send()?;
        self.json(response)
    }

    // BEGIN LLM EDIT: Fetch the existing publication timestamp before editing a post.
    pub fn get_post(&self, id: i64) -> Result<PostResponse, Box<dyn std::error::Error>> {
        let response = self
            .request(self.http.get(format!("{}/api/posts/{id}", self.base_url)))
            .send()?;
        self.json(response)
    }
    // END LLM EDIT

    pub fn update_post(
        &self,
        id: i64,
        payload: &PostPayload,
    ) -> Result<(), Box<dyn std::error::Error>> {
        let response = self
            .request(
                self.http
                    .put(format!("{}/api/posts/{id}", self.base_url))
                    .json(payload),
            )
            .send()?;
        Self::ensure_success(response)?;
        Ok(())
    }

    pub fn delete_post(&self, id: i64) -> Result<(), Box<dyn std::error::Error>> {
        let response = self
            .request(
                self.http
                    .delete(format!("{}/api/posts/{id}", self.base_url)),
            )
            .send()?;
        Self::ensure_success(response)?;
        Ok(())
    }

    pub fn list_projects(&self) -> Result<Vec<Project>, Box<dyn std::error::Error>> {
        let response = self
            .request(self.http.get(format!("{}/api/projects", self.base_url)))
            .send()?;
        self.json(response)
    }

    pub fn create_project(&self, project: &Project) -> Result<(), Box<dyn std::error::Error>> {
        let response = self
            .request(
                self.http
                    .post(format!("{}/api/projects", self.base_url))
                    .json(project),
            )
            .send()?;
        Self::ensure_success(response)?;
        Ok(())
    }

    pub fn update_project(
        &self,
        id: i64,
        project: &Project,
    ) -> Result<(), Box<dyn std::error::Error>> {
        let response = self
            .request(
                self.http
                    .put(format!("{}/api/projects/{id}", self.base_url))
                    .json(project),
            )
            .send()?;
        Self::ensure_success(response)?;
        Ok(())
    }

    pub fn delete_project(&self, id: i64) -> Result<(), Box<dyn std::error::Error>> {
        let response = self
            .request(
                self.http
                    .delete(format!("{}/api/projects/{id}", self.base_url)),
            )
            .send()?;
        Self::ensure_success(response)?;
        Ok(())
    }
}
