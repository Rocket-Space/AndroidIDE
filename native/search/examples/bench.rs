use androidide_search_core::search;
use std::fs;
use std::path::Path;
use std::time::Instant;

fn main() {
    let base = std::env::temp_dir().join("aid-search-bench");

    for count in [1_000usize, 10_000] {
        let dir = base.join(format!("tree-{count}"));
        ensure_tree(&dir, || generate_tree(&dir, count));
        run_scenario(&format!("{count} archivos"), &dir, "targetSymbol");
    }

    let dir = base.join("tree-with-excluded-10000");
    ensure_tree(&dir, || {
        generate_tree(&dir, 10_000);
        for excluded in [".git", "build", "target", ".gradle", "node_modules"] {
            let excluded_dir = dir.join(excluded);
            for sub in 0..20 {
                let sub = excluded_dir.join(format!("sub-{sub}"));
                fs::create_dir_all(&sub).unwrap();
                for f in 0..100 {
                    fs::write(
                        sub.join(format!("file-{f}.kt")),
                        "targetSymbol\n".repeat(20),
                    )
                    .unwrap();
                }
            }
        }
    });
    run_scenario("10k archivos + 10k excluibles", &dir, "targetSymbol");

    if std::env::var("AID_BENCH_50K").as_deref() == Ok("1") {
        let dir = base.join("tree-50000");
        ensure_tree(&dir, || generate_tree(&dir, 50_000));
        run_scenario("50k archivos", &dir, "targetSymbol");
    }
}

fn ensure_tree(dir: &Path, generate: impl FnOnce()) {
    if dir.join(".complete").exists() {
        return;
    }
    let _ = fs::remove_dir_all(dir);
    generate();
    fs::write(dir.join(".complete"), b"").unwrap();
}

fn run_scenario(label: &str, dir: &Path, query: &str) {
    let exts = vec![".kt".to_string()];
    let mut timings = Vec::new();
    let mut matches = 0usize;
    let mut files_with_matches = 0usize;

    for _ in 0..3 {
        let start = Instant::now();
        let results = search(&[dir.to_path_buf()], &exts, query);
        timings.push(start.elapsed());
        matches = results.iter().map(|file| file.matches.len()).sum();
        files_with_matches = results.len();
    }

    timings.sort();
    let median = timings[timings.len() / 2];
    let best = timings[0];
    let (rss_kb, hwm_kb) = memory_kb();
    println!(
        "{label:>32}: min {best:>10?}  mediana {median:>10?}  \
         archivos con match {files_with_matches:>5}  matches {matches:>6}  \
         RSS {rss_kb:>7} kB  pico {hwm_kb:>7} kB"
    );
}

fn memory_kb() -> (u64, u64) {
    let mut rss = 0;
    let mut hwm = 0;
    if let Ok(status) = fs::read_to_string("/proc/self/status") {
        for line in status.lines() {
            if let Some(value) = line.strip_prefix("VmRSS:") {
                rss = parse_kb(value);
            } else if let Some(value) = line.strip_prefix("VmHWM:") {
                hwm = parse_kb(value);
            }
        }
    }
    (rss, hwm)
}

fn parse_kb(value: &str) -> u64 {
    value
        .trim()
        .trim_end_matches(" kB")
        .trim()
        .parse()
        .unwrap_or(0)
}

fn generate_tree(dir: &Path, count: usize) {
    for i in 0..count {
        let sub = dir.join(format!("pkg-{}", i / 100));
        fs::create_dir_all(&sub).unwrap();
        let mut content = String::new();
        for line in 0..50 {
            if i % 10 == 0 && line == 25 {
                content.push_str("val x = targetSymbol\n");
            } else {
                content.push_str(&format!("val value{line} = {line}\n"));
            }
        }
        fs::write(sub.join(format!("File{i}.kt")), content).unwrap();
    }
}
