//! Blog package discovery and local media validation.
//!
//! Disclaimer: Written by an LLM. This file discovers one Markdown file,
//! collects supported media assets, and validates them before upload.

use crate::media_format::MediaFormat;
use image::ImageReader;
use std::fs;
use std::path::{Path, PathBuf};

pub struct BlogPackage {
    pub markdown_file: PathBuf,
    pub media_files: Vec<PathBuf>,
}

pub fn validate_media(path: &Path) -> Result<MediaFormat, Box<dyn std::error::Error>> {
    if !path.is_file() {
        return Err(format!("Media file does not exist: {}", path.display()).into());
    }

    let format = MediaFormat::from_path(path)
        .ok_or_else(|| format!("Unsupported media format: {}", path.display()))?;
    let file_size = fs::metadata(path)?.len();
    if file_size > format.max_file_size_bytes() {
        let max_size_mib = format.max_file_size_bytes() / (1024 * 1024);
        return Err(format!(
            "{} exceeds the {max_size_mib} MiB {} limit",
            path.display(),
            format.file_extension()
        )
        .into());
    }

    if format == MediaFormat::Jpeg {
        let image = ImageReader::open(path)?.with_guessed_format()?.decode()?;
        if image.width() > MediaFormat::MAX_JPEG_DIMENSION_PIXELS
            || image.height() > MediaFormat::MAX_JPEG_DIMENSION_PIXELS
        {
            return Err(format!(
                "Image {} exceeds the server limit of {} pixels per dimension",
                path.display(),
                MediaFormat::MAX_JPEG_DIMENSION_PIXELS
            )
            .into());
        }
    }

    Ok(format)
}

pub fn collect_media(input_path: &str) -> Result<Vec<PathBuf>, Box<dyn std::error::Error>> {
    let path = std::path::Path::new(input_path);
    if !path.is_dir() {
        return Err(format!("Media directory does not exist: {}", path.display()).into());
    }

    let mut media_files = Vec::new();
    for entry in fs::read_dir(path)? {
        let entry_path = entry?.path();
        if MediaFormat::from_path(&entry_path).is_some() {
            media_files.push(entry_path);
        }
    }
    media_files.sort();

    if media_files.is_empty() {
        return Err(format!("No supported media files found in {}", path.display()).into());
    }

    for media_file in &media_files {
        validate_media(media_file)?;
    }
    Ok(media_files)
}

pub fn collect_package(input_path: &str) -> Result<BlogPackage, Box<dyn std::error::Error>> {
    let mut md_files = Vec::new();
    let mut media_files = Vec::new();

    let path = std::path::Path::new(input_path);
    if path.is_dir() {
        for entry in fs::read_dir(path)? {
            let entry_path = entry?.path();
            if let Some(ext) = entry_path.extension().and_then(|e| e.to_str()) {
                if ext.eq_ignore_ascii_case("md") {
                    md_files.push(entry_path);
                } else if MediaFormat::from_extension(ext).is_some() {
                    media_files.push(entry_path);
                }
            }
        }
    }

    if md_files.len() != 1 {
        return Err(format!(
            "Error: Expected exactly 1 .md file, found {}",
            md_files.len()
        )
        .into());
    }

    for media_file in &media_files {
        validate_media(media_file)?;
    }

    Ok(BlogPackage {
        markdown_file: md_files.remove(0),
        media_files,
    })
}

#[cfg(test)]
mod tests {
    use super::validate_media;
    use crate::media_format::MediaFormat;
    use image::{Rgb, RgbImage};
    use std::fs;
    use std::path::Path;

    fn write_jpeg(path: &Path, width: u32, height: u32) {
        RgbImage::from_pixel(width, height, Rgb([120, 120, 120]))
            .save(path)
            .unwrap();
    }

    #[test]
    fn accepts_4k_jpeg_dimensions_and_rejects_dimensions_over_limit() {
        let accepted_path = std::env::temp_dir().join(format!(
            "clams-cli-jpeg-4k-{}-accepted.jpeg",
            std::process::id()
        ));
        write_jpeg(&accepted_path, 3840, 2160);
        let accepted = validate_media(&accepted_path);
        fs::remove_file(&accepted_path).unwrap();
        assert_eq!(accepted.unwrap(), MediaFormat::Jpeg);

        let rejected_path = std::env::temp_dir().join(format!(
            "clams-cli-jpeg-4k-{}-rejected.jpeg",
            std::process::id()
        ));
        write_jpeg(&rejected_path, 3841, 1);
        let rejected = validate_media(&rejected_path);
        fs::remove_file(&rejected_path).unwrap();
        assert!(rejected.unwrap_err().to_string().contains("3840 pixels"));
    }
}
