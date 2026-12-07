use std::path::Path;

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum MediaFormat {
    Jpeg,
    Mp4,
}

impl MediaFormat {
    pub const MAX_JPEG_DIMENSION_PIXELS: u32 = 3840;

    pub fn from_extension(extension: &str) -> Option<Self> {
        [Self::Jpeg, Self::Mp4]
            .into_iter()
            .find(|format| extension.eq_ignore_ascii_case(format.file_extension()))
    }

    pub fn from_path(path: &Path) -> Option<Self> {
        path.extension()
            .and_then(|extension| extension.to_str())
            .and_then(Self::from_extension)
    }

    pub const fn file_extension(self) -> &'static str {
        match self {
            Self::Jpeg => "jpeg",
            Self::Mp4 => "mp4",
        }
    }

    pub const fn mime_type(self) -> &'static str {
        match self {
            Self::Jpeg => "image/jpeg",
            Self::Mp4 => "video/mp4",
        }
    }

    pub const fn max_file_size_bytes(self) -> u64 {
        match self {
            Self::Jpeg => 20 * 1024 * 1024,
            Self::Mp4 => 250 * 1024 * 1024,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::MediaFormat;

    #[test]
    fn recognizes_supported_extension_case_insensitively() {
        assert_eq!(MediaFormat::from_extension("jpeg"), Some(MediaFormat::Jpeg));
        assert_eq!(MediaFormat::from_extension("JPEG"), Some(MediaFormat::Jpeg));
    }

    #[test]
    fn rejects_unsupported_extension() {
        assert_eq!(MediaFormat::from_extension("png"), None);
    }

    #[test]
    fn recognizes_mp4_and_uses_video_limit() {
        assert_eq!(MediaFormat::from_extension("MP4"), Some(MediaFormat::Mp4));
        assert_eq!(MediaFormat::Mp4.mime_type(), "video/mp4");
        assert_eq!(MediaFormat::Mp4.max_file_size_bytes(), 250 * 1024 * 1024);
    }
}
