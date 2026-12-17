use memchr::memmem;
use std::fs;
use std::path::{Path, PathBuf};
use walkdir::WalkDir;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct MatchInfo {
    pub start_line: usize,
    pub start_col: usize,
    pub end_line: usize,
    pub end_col: usize,
    pub snippet: String,
    pub matched: String,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct FileMatches {
    pub path: PathBuf,
    pub matches: Vec<MatchInfo>,
}

pub fn search(dirs: &[PathBuf], exts: &[String], query: &str) -> Vec<FileMatches> {
    let mut result = Vec::new();
    if query.is_empty() {
        return result;
    }

    for dir in dirs {
        for entry in WalkDir::new(dir).into_iter().filter_map(Result::ok) {
            if !entry.file_type().is_file() {
                continue;
            }

            let path = entry.path();
            if !accepts(path, exts) {
                continue;
            }

            let bytes = match fs::read(path) {
                Ok(bytes) => bytes,
                Err(_) => continue,
            };
            let text = match std::str::from_utf8(&bytes) {
                Ok(text) => text,
                Err(_) => continue,
            };
            if text.trim().is_empty() {
                continue;
            }

            let matches = search_in_text(text, query);
            if !matches.is_empty() {
                result.push(FileMatches {
                    path: path.to_path_buf(),
                    matches,
                });
            }
        }
    }

    result
}

fn accepts(path: &Path, exts: &[String]) -> bool {
    if exts.is_empty() {
        return true;
    }

    let name = match path.file_name().and_then(|name| name.to_str()) {
        Some(name) => name,
        None => return false,
    };

    exts.iter().any(|ext| name.ends_with(ext))
}

pub fn search_in_text(text: &str, query: &str) -> Vec<MatchInfo> {
    let mut matches = Vec::new();
    if query.is_empty() {
        return matches;
    }

    let starts = line_starts(text);
    for start in memmem::find_iter(text.as_bytes(), query.as_bytes()) {
        let end = start + query.len();
        let (start_line, start_col) = line_col(&starts, text, start);
        let (end_line, end_col) = line_col(&starts, text, end);
        matches.push(MatchInfo {
            start_line,
            start_col,
            end_line,
            end_col,
            snippet: snippet(text, start, end),
            matched: text[start..end].to_string(),
        });
    }

    matches
}

fn line_starts(text: &str) -> Vec<usize> {
    let mut starts = vec![0];
    starts.extend(memchr::memchr_iter(b'\n', text.as_bytes()).map(|idx| idx + 1));
    starts
}

fn line_col(starts: &[usize], text: &str, offset: usize) -> (usize, usize) {
    let line = match starts.binary_search(&offset) {
        Ok(line) => line,
        Err(next) => next - 1,
    };
    let col = text[starts[line]..offset].encode_utf16().count();
    (line, col)
}

fn snippet(text: &str, start: usize, end: usize) -> String {
    let mut from = start.saturating_sub(30);
    let mut to = end.saturating_add(31).min(text.len());

    while from > 0 && !text.is_char_boundary(from) {
        from -= 1;
    }
    while to < text.len() && !text.is_char_boundary(to) {
        to += 1;
    }

    let raw = format!("...{}", &text[from..to]);
    let trimmed = raw.trim_matches(|c: char| c <= ' ');
    let wrapped = format!("{}...", trimmed);
    collapse_whitespace(&wrapped)
}

fn collapse_whitespace(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    let mut in_space = false;
    for c in text.chars() {
        if matches!(c, ' ' | '\t' | '\n' | '\u{0B}' | '\u{0C}' | '\r') {
            if !in_space {
                out.push(' ');
                in_space = true;
            }
        } else {
            out.push(c);
            in_space = false;
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn finds_single_match() {
        let text = "class Foo {\n  int bar = 1;\n}";
        let matches = search_in_text(text, "bar");
        assert_eq!(matches.len(), 1);
        assert_eq!(matches[0].start_line, 1);
        assert_eq!(matches[0].start_col, 6);
        assert_eq!(matches[0].end_line, 1);
        assert_eq!(matches[0].end_col, 9);
        assert_eq!(matches[0].matched, "bar");
    }

    #[test]
    fn finds_multiple_matches() {
        let matches = search_in_text("aba aba\naba", "aba");
        assert_eq!(matches.len(), 3);
        assert_eq!((matches[1].start_line, matches[1].start_col), (0, 4));
        assert_eq!((matches[2].start_line, matches[2].start_col), (1, 0));
    }

    #[test]
    fn finds_multiline_match() {
        let matches = search_in_text("aa\nbb\ncc", "a\nb");
        assert_eq!(matches.len(), 1);
        assert_eq!((matches[0].start_line, matches[0].start_col), (0, 1));
        assert_eq!((matches[0].end_line, matches[0].end_col), (1, 1));
    }

    #[test]
    fn columns_are_utf16_units() {
        let text = "a😀b target";
        let matches = search_in_text(text, "target");
        assert_eq!(matches[0].start_col, 5);
    }

    #[test]
    fn snippet_wraps_and_collapses() {
        let text = "x".repeat(40) + "  hello\nworld " + &"y".repeat(40);
        let matches = search_in_text(&text, "hello");
        assert_eq!(matches.len(), 1);
        let snippet = &matches[0].snippet;
        assert!(snippet.starts_with("..."));
        assert!(snippet.ends_with("..."));
        assert!(snippet.contains("hello world"));
        assert!(!snippet.contains('\n'));
    }

    #[test]
    fn end_at_line_start_maps_to_next_line() {
        let matches = search_in_text("ab\ncd", "ab\n");
        assert_eq!((matches[0].end_line, matches[0].end_col), (1, 0));
    }

    #[test]
    fn searches_files_with_extension_filter() {
        let dir = std::env::temp_dir().join(format!("aid-search-test-{}", std::process::id()));
        let sub = dir.join("sub");
        fs::create_dir_all(&sub).unwrap();
        fs::write(dir.join("A.kt"), "val target = 1").unwrap();
        fs::write(sub.join("B.txt"), "target here").unwrap();
        fs::write(dir.join("C.kt"), "nothing").unwrap();

        let exts = vec![".kt".to_string()];
        let results = search(&[dir.clone()], &exts, "target");
        assert_eq!(results.len(), 1);
        assert_eq!(results[0].path, dir.join("A.kt"));

        let results = search(&[dir.clone()], &[], "target");
        assert_eq!(results.len(), 2);

        fs::remove_dir_all(dir).unwrap();
    }
}
