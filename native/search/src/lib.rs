use memchr::memmem;
use std::fs;
use std::io::Read;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicUsize, Ordering};
use std::sync::mpsc::sync_channel;
use std::sync::{Arc, Mutex};
use walkdir::WalkDir;

const CHUNK_SIZE: usize = 64 * 1024;
const SMALL_FILE: u64 = CHUNK_SIZE as u64;

pub const DEFAULT_EXCLUDED_DIRS: &[&str] = &[
    ".git",
    ".gradle",
    ".idea",
    ".vscode",
    "build",
    "target",
    "node_modules",
    ".cxx",
    ".kotlin",
    "__pycache__",
    ".cache",
    "tmp",
    "temp",
];

#[derive(Debug, Clone)]
pub struct SearchOptions {
    pub excluded_dirs: Vec<String>,
    pub max_file_size: u64,
    pub max_results: usize,
    pub workers: usize,
    pub cancel: Arc<AtomicBool>,
}

impl Default for SearchOptions {
    fn default() -> Self {
        let workers = std::thread::available_parallelism()
            .map(|value| value.get())
            .unwrap_or(1)
            .min(2);

        Self {
            excluded_dirs: DEFAULT_EXCLUDED_DIRS
                .iter()
                .map(|dir| dir.to_string())
                .collect(),
            max_file_size: 4 * 1024 * 1024,
            max_results: 10_000,
            workers,
            cancel: Arc::new(AtomicBool::new(false)),
        }
    }
}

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
    search_with(dirs, exts, query, SearchOptions::default())
}

pub fn search_with(
    dirs: &[PathBuf],
    exts: &[String],
    query: &str,
    options: SearchOptions,
) -> Vec<FileMatches> {
    if query.is_empty() || dirs.is_empty() {
        return Vec::new();
    }

    let files = collect_files(dirs, exts, &options);
    if files.is_empty() {
        return Vec::new();
    }

    const BATCH_SIZE: usize = 64;

    let found = AtomicUsize::new(0);
    let (sender, receiver) = sync_channel::<Vec<(usize, PathBuf)>>(options.workers.max(1) * 2);
    let receiver = Arc::new(Mutex::new(receiver));

    let workers = options.workers.max(1).min(files.len());
    let options = &options;
    let per_worker: Vec<Vec<(usize, FileMatches)>> = std::thread::scope(|scope| {
        let mut handles = Vec::with_capacity(workers);
        for _ in 0..workers {
            let receiver = Arc::clone(&receiver);
            let found = &found;

            handles.push(scope.spawn(move || {
                let mut local = Vec::new();
                loop {
                    if options.cancel.load(Ordering::Relaxed) {
                        break;
                    }

                    let batch = match receiver
                        .lock()
                        .unwrap_or_else(|poisoned| poisoned.into_inner())
                        .recv()
                    {
                        Ok(batch) => batch,
                        Err(_) => break,
                    };

                    for (index, path) in batch {
                        if options.cancel.load(Ordering::Relaxed)
                            || found.load(Ordering::Relaxed) >= options.max_results
                        {
                            return local;
                        }

                        let matches = search_file(&path, query, options);
                        if !matches.is_empty() {
                            let total =
                                found.fetch_add(matches.len(), Ordering::Relaxed) + matches.len();
                            local.push((index, FileMatches { path, matches }));
                            if total >= options.max_results {
                                options.cancel.store(true, Ordering::Relaxed);
                            }
                        }
                    }
                }
                local
            }));
        }

        drop(receiver);

        let found = &found;
        scope.spawn(move || {
            let mut batch = Vec::with_capacity(BATCH_SIZE);
            for (index, file) in files.into_iter().enumerate() {
                if options.cancel.load(Ordering::Relaxed)
                    || found.load(Ordering::Relaxed) >= options.max_results
                {
                    return;
                }

                batch.push((index, file));
                if batch.len() == BATCH_SIZE {
                    let full = std::mem::replace(&mut batch, Vec::with_capacity(BATCH_SIZE));
                    if sender.send(full).is_err() {
                        return;
                    }
                }
            }

            if !batch.is_empty() {
                let _ = sender.send(batch);
            }
        });

        handles
            .into_iter()
            .map(|handle| handle.join().unwrap())
            .collect()
    });

    let mut collected: Vec<(usize, FileMatches)> = per_worker.into_iter().flatten().collect();
    collected.sort_by_key(|(index, _)| *index);
    let mut output: Vec<FileMatches> = collected.into_iter().map(|(_, value)| value).collect();
    let mut remaining = options.max_results;
    for file in &mut output {
        if remaining == 0 {
            file.matches.clear();
            continue;
        }
        if file.matches.len() > remaining {
            file.matches.truncate(remaining);
        }
        remaining -= file.matches.len();
    }
    output.retain(|file| !file.matches.is_empty());

    output
}

fn collect_files(dirs: &[PathBuf], exts: &[String], options: &SearchOptions) -> Vec<PathBuf> {
    let mut files = Vec::new();
    for dir in dirs {
        let walker = WalkDir::new(dir)
            .follow_links(false)
            .into_iter()
            .filter_entry(|entry| {
                if !entry.file_type().is_dir() {
                    return true;
                }
                let name = entry.file_name().to_string_lossy();
                !options.excluded_dirs.iter().any(|dir| dir == &name)
            });

        for entry in walker.filter_map(Result::ok) {
            if options.cancel.load(Ordering::Relaxed) {
                return files;
            }
            if entry.file_type().is_file() && accepts(entry.path(), exts) {
                files.push(entry.into_path());
            }
        }
    }
    files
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

fn search_file(path: &Path, query: &str, options: &SearchOptions) -> Vec<MatchInfo> {
    let size = match fs::metadata(path) {
        Ok(meta) => meta.len(),
        Err(_) => return Vec::new(),
    };

    if size > options.max_file_size {
        return Vec::new();
    }

    if size <= SMALL_FILE {
        let bytes = match fs::read(path) {
            Ok(bytes) => bytes,
            Err(_) => return Vec::new(),
        };
        let text = match std::str::from_utf8(&bytes) {
            Ok(text) => text,
            Err(_) => return Vec::new(),
        };
        if text.trim().is_empty() {
            return Vec::new();
        }
        return search_in_text(text, query);
    }

    if !contains_match_streaming(path, query, options) {
        return Vec::new();
    }

    let bytes = match fs::read(path) {
        Ok(bytes) => bytes,
        Err(_) => return Vec::new(),
    };
    let text = match std::str::from_utf8(&bytes) {
        Ok(text) => text,
        Err(_) => return Vec::new(),
    };
    search_in_text(text, query)
}

fn contains_match_streaming(path: &Path, query: &str, options: &SearchOptions) -> bool {
    let mut file = match fs::File::open(path) {
        Ok(file) => file,
        Err(_) => return false,
    };

    let query = query.as_bytes();
    let overlap = query.len().saturating_sub(1);
    let mut buffer = vec![0u8; CHUNK_SIZE + overlap];
    let mut filled = 0usize;

    loop {
        if options.cancel.load(Ordering::Relaxed) {
            return false;
        }

        let read = match file.read(&mut buffer[filled..]) {
            Ok(read) => read,
            Err(_) => return false,
        };
        let end = filled + read;
        if end == 0 {
            return false;
        }

        if memmem::find(&buffer[..end], query).is_some() {
            return true;
        }

        if read == 0 {
            return false;
        }

        if end > overlap {
            buffer.copy_within(end - overlap..end, 0);
            filled = overlap;
        } else {
            filled = end;
        }
    }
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
    use std::fs;
    use std::os::unix::fs::PermissionsExt;

    fn temp_dir(name: &str) -> PathBuf {
        let dir = std::env::temp_dir().join(format!("aid-search-{name}-{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).unwrap();
        dir
    }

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
        let dir = temp_dir("ext");
        fs::write(dir.join("A.kt"), "val target = 1").unwrap();
        fs::write(dir.join("B.txt"), "target here").unwrap();

        let exts = vec![".kt".to_string()];
        let results = search(std::slice::from_ref(&dir), &exts, "target");
        assert_eq!(results.len(), 1);
        assert_eq!(results[0].path, dir.join("A.kt"));

        let results = search(std::slice::from_ref(&dir), &[], "target");
        assert_eq!(results.len(), 2);
        fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn skips_excluded_directories() {
        let dir = temp_dir("excluded");
        fs::create_dir_all(dir.join("src")).unwrap();
        fs::create_dir_all(dir.join(".git/objects")).unwrap();
        fs::create_dir_all(dir.join("build/outputs")).unwrap();
        fs::write(dir.join("src/Main.kt"), "target").unwrap();
        fs::write(dir.join(".git/objects/blob.kt"), "target").unwrap();
        fs::write(dir.join("build/outputs/gen.kt"), "target").unwrap();

        let results = search(std::slice::from_ref(&dir), &[], "target");
        assert_eq!(results.len(), 1);
        assert_eq!(results[0].path, dir.join("src/Main.kt"));
        fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn reads_large_files_in_blocks() {
        let dir = temp_dir("large");
        let path = dir.join("Large.kt");
        let mut content = "x".repeat(300_000);
        content.push_str("targetSymbol");
        content.push_str(&"y".repeat(300_000));
        fs::write(&path, content).unwrap();

        let results = search(std::slice::from_ref(&dir), &[], "targetSymbol");
        assert_eq!(results.len(), 1);
        assert_eq!(results[0].matches.len(), 1);
        fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn skips_binary_files() {
        let dir = temp_dir("binary");
        fs::write(dir.join("bin.kt"), [0xff, 0xfe, 0x00, 0x74]).unwrap();
        fs::write(dir.join("text.kt"), "target").unwrap();
        let results = search(std::slice::from_ref(&dir), &[], "target");
        assert_eq!(results.len(), 1);
        fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn searches_deep_directories() {
        let dir = temp_dir("deep");
        let mut path = dir.clone();
        for level in 0..20 {
            path = path.join(format!("level{level}"));
        }
        fs::create_dir_all(&path).unwrap();
        fs::write(path.join("Deep.kt"), "target").unwrap();
        let results = search(std::slice::from_ref(&dir), &[], "target");
        assert_eq!(results.len(), 1);
        fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn handles_unreadable_files() {
        let dir = temp_dir("perm");
        let path = dir.join("secret.kt");
        fs::write(&path, "target").unwrap();
        fs::set_permissions(&path, fs::Permissions::from_mode(0o000)).unwrap();
        let results = search(std::slice::from_ref(&dir), &[], "target");
        fs::set_permissions(&path, fs::Permissions::from_mode(0o644)).unwrap();
        assert!(results.is_empty());
        fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn does_not_follow_symlinks() {
        let dir = temp_dir("symlink");
        let real = dir.join("real");
        fs::create_dir_all(&real).unwrap();
        fs::write(real.join("A.kt"), "target").unwrap();
        std::os::unix::fs::symlink(&real, dir.join("link")).unwrap();

        let results = search(&[dir.clone()], &[], "target");
        assert_eq!(results.len(), 1);
        assert_eq!(results[0].path, real.join("A.kt"));
        fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn handles_symlink_cycles() {
        let dir = temp_dir("cycle");
        let sub = dir.join("sub");
        fs::create_dir_all(&sub).unwrap();
        fs::write(sub.join("A.kt"), "target").unwrap();
        std::os::unix::fs::symlink(&dir, sub.join("loop")).unwrap();

        let results = search(&[dir.clone()], &[], "target");
        assert_eq!(results.len(), 1);
        fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn skips_files_larger_than_max_file_size() {
        let dir = temp_dir("maxsize");
        fs::write(dir.join("small.kt"), "target").unwrap();
        fs::write(dir.join("big.kt"), format!("{}target", "x".repeat(200_000))).unwrap();

        let options = SearchOptions {
            max_file_size: 100_000,
            ..Default::default()
        };
        let results = search_with(&[dir.clone()], &[], "target", options);
        assert_eq!(results.len(), 1);
        assert!(results[0].path.ends_with("small.kt"));
        fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn accepts_custom_excluded_directories() {
        let dir = temp_dir("custom-excluded");
        fs::create_dir_all(dir.join("generated")).unwrap();
        fs::write(dir.join("generated/A.kt"), "target").unwrap();
        fs::write(dir.join("B.kt"), "target").unwrap();

        let options = SearchOptions {
            excluded_dirs: vec!["generated".to_string()],
            ..Default::default()
        };
        let results = search_with(&[dir.clone()], &[], "target", options);
        assert_eq!(results.len(), 1);
        assert!(results[0].path.ends_with("B.kt"));
        fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn respects_cancellation() {
        let dir = temp_dir("cancel");
        for i in 0..50 {
            fs::write(dir.join(format!("F{i}.kt")), "target").unwrap();
        }
        let options = SearchOptions {
            cancel: Arc::new(AtomicBool::new(true)),
            ..Default::default()
        };
        let results = search_with(std::slice::from_ref(&dir), &[], "target", options);
        assert!(results.is_empty());
        fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn respects_max_results() {
        let dir = temp_dir("max");
        for i in 0..50 {
            fs::write(dir.join(format!("F{i}.kt")), "target target").unwrap();
        }
        let options = SearchOptions {
            max_results: 5,
            ..Default::default()
        };
        let results = search_with(std::slice::from_ref(&dir), &[], "target", options);
        let total: usize = results.iter().map(|file| file.matches.len()).sum();
        assert_eq!(total, 5);
        fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn searches_unicode_content_and_names() {
        let dir = temp_dir("unicode");
        fs::write(dir.join("ñandú-😀.kt"), "val ñ = \"búsqueda\"").unwrap();
        let results = search(std::slice::from_ref(&dir), &[], "búsqueda");
        assert_eq!(results.len(), 1);
        fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn handles_empty_and_missing_dirs() {
        let dir = temp_dir("missing");
        let missing = dir.join("does-not-exist");
        assert!(search(&[missing], &[], "target").is_empty());
        fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn keeps_walk_order() {
        let dir = temp_dir("order");
        for name in ["A.kt", "B.kt", "C.kt"] {
            fs::write(dir.join(name), "target").unwrap();
        }
        let results = search(std::slice::from_ref(&dir), &[], "target");
        let names: Vec<String> = results
            .iter()
            .map(|file| file.path.file_name().unwrap().to_string_lossy().to_string())
            .collect();
        let expected: Vec<String> = walkdir::WalkDir::new(&dir)
            .into_iter()
            .filter_map(Result::ok)
            .filter(|entry| entry.file_type().is_file())
            .map(|entry| entry.file_name().to_string_lossy().to_string())
            .collect();
        assert_eq!(names, expected);
        fs::remove_dir_all(dir).unwrap();
    }
}
