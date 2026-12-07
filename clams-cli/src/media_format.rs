use std::path::Path;

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum MediaFormat {
    Jpeg,
}

impl MediaFormat {
    pub fn from_extension(extension: &str) -> Option<Self> {
        if extension.eq_ignore_ascii_case(Self::Jpeg.file_extension()) {
            Some(Self::Jpeg)
        } else {
            None
        }
    }

    pub fn from_path(path: &Path) -> Option<Self> {
        path.extension()
            .and_then(|extension| extension.to_str())
            .and_then(Self::from_extension)
    }

    pub const fn file_extension(self) -> &'static str {
        match self {
            Self::Jpeg => "jpeg",
        }
    }

    pub const fn mime_type(self) -> &'static str {
        match self {
            Self::Jpeg => "image/jpeg",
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
}
