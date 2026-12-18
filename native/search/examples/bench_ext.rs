use androidide_search_core::{search_with, SearchOptions};
use std::fs;
use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use std::time::{Duration, Instant};

fn main() {
    let base = std::env::temp_dir().join("aid-search-bench-ext");

    large_files(&base);
    max_results(&base);
    cancellation(&base);
}

fn large_files(base: &Path) {
    let dir = base.join("large");
    if !dir.exists() {
        fs::create_dir_all(&dir).unwrap();
        for i in 0..100 {
            let mut content = "x".repeat(2 * 1024 * 1024 - 64);
            content.push_str("targetSymbol");
            content.push_str(&"y".repeat(32));
            fs::write(dir.join(format!("Large{i}.kt")), content).unwrap();
        }
    }

    let start = Instant::now();
    let results = search_with(&[dir], &[], "targetSymbol", SearchOptions::default());
    let elapsed = start.elapsed();
    let matches: usize = results.iter().map(|file| file.matches.len()).sum();
    println!(
        "{:>32}: {:>10?}  archivos con match {:>5}  matches {:>6}  pico {:>7} kB",
        "100 archivos de 2 MB",
        elapsed,
        results.len(),
        matches,
        memory_kb()
    );
}

fn max_results(base: &Path) {
    let dir = base.join("many-matches");
    if !dir.exists() {
        fs::create_dir_all(&dir).unwrap();
        for i in 0..5_000 {
            fs::write(dir.join(format!("F{i}.kt")), "target target target\n").unwrap();
        }
    }

    let options = SearchOptions {
        max_results: 1_000,
        ..Default::default()
    };
    let start = Instant::now();
    let results = search_with(&[dir], &[], "target", options);
    let elapsed = start.elapsed();
    let matches: usize = results.iter().map(|file| file.matches.len()).sum();
    println!(
        "{:>32}: {:>10?}  archivos con match {:>5}  matches {:>6}  pico {:>7} kB",
        "5k archivos, límite 1000",
        elapsed,
        results.len(),
        matches,
        memory_kb()
    );
}

fn cancellation(base: &Path) {
    let dir = base.join("cancel");
    if !dir.exists() {
        fs::create_dir_all(&dir).unwrap();
        for i in 0..20_000 {
            fs::write(dir.join(format!("F{i}.kt")), "target\n".repeat(200)).unwrap();
        }
    }

    let cancel = Arc::new(AtomicBool::new(false));
    let options = SearchOptions {
        cancel: Arc::clone(&cancel),
        max_results: usize::MAX,
        ..Default::default()
    };

    let start = Instant::now();
    std::thread::spawn({
        let cancel = Arc::clone(&cancel);
        move || {
            std::thread::sleep(Duration::from_millis(20));
            cancel.store(true, Ordering::SeqCst);
        }
    });

    let results = search_with(&[dir], &[], "target", options);
    let elapsed = start.elapsed();
    println!(
        "{:>32}: {:>10?} (cancelado a los 20 ms)  archivos con match {:>5}  pico {:>7} kB",
        "20k archivos, cancelación",
        elapsed,
        results.len(),
        memory_kb()
    );
}

fn memory_kb() -> u64 {
    if let Ok(status) = fs::read_to_string("/proc/self/status") {
        for line in status.lines() {
            if let Some(value) = line.strip_prefix("VmHWM:") {
                return value
                    .trim()
                    .trim_end_matches(" kB")
                    .trim()
                    .parse()
                    .unwrap_or(0);
            }
        }
    }
    0
}
