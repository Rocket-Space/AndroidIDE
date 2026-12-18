use androidide_search_core::{search_with, SearchOptions};
use jni::objects::{JClass, JObject, JObjectArray, JString};
use jni::sys::jobjectArray;
use jni::JNIEnv;
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, LazyLock, Mutex};

static ACTIVE_SEARCHES: LazyLock<Mutex<Vec<Arc<AtomicBool>>>> =
    LazyLock::new(|| Mutex::new(Vec::new()));

fn active_searches() -> std::sync::MutexGuard<'static, Vec<Arc<AtomicBool>>> {
    ACTIVE_SEARCHES
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner())
}

#[no_mangle]
pub extern "system" fn Java_com_itsaky_androidide_utils_NativeSearch_search(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    dirs: JObjectArray<'_>,
    exts: JObjectArray<'_>,
    query: JString<'_>,
) -> jobjectArray {
    match run(&mut env, &dirs, &exts, &query) {
        Ok(result) => result,
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_itsaky_androidide_utils_NativeSearch_cancelActiveSearches(
    _env: JNIEnv<'_>,
    _class: JClass<'_>,
) {
    let flags: Vec<Arc<AtomicBool>> = active_searches().drain(..).collect();
    for flag in flags {
        flag.store(true, Ordering::SeqCst);
    }
}

fn run(
    env: &mut JNIEnv<'_>,
    dirs: &JObjectArray<'_>,
    exts: &JObjectArray<'_>,
    query: &JString<'_>,
) -> jni::errors::Result<jobjectArray> {
    let query: String = env.get_string(query)?.into();
    let dirs: Vec<PathBuf> = read_strings(env, dirs)
        .into_iter()
        .map(PathBuf::from)
        .collect();
    let exts = read_strings(env, exts);

    let cancel = Arc::new(AtomicBool::new(false));
    active_searches().push(Arc::clone(&cancel));
    let results = search_with(
        &dirs,
        &exts,
        &query,
        SearchOptions {
            cancel: Arc::clone(&cancel),
            ..Default::default()
        },
    );
    active_searches().retain(|flag| !Arc::ptr_eq(flag, &cancel));

    let string_class = env.find_class("java/lang/String")?;
    let total: usize = results.iter().map(|file| file.matches.len()).sum();
    let outer_class = env.find_class("java/lang/Object")?;
    let outer = env.new_object_array(total as i32, outer_class, JObject::null())?;

    let mut index = 0;
    for file in &results {
        let path = file.path.to_string_lossy();
        for matched in &file.matches {
            env.with_local_frame(16, |env| -> jni::errors::Result<()> {
                let start_line = matched.start_line.to_string();
                let start_col = matched.start_col.to_string();
                let end_line = matched.end_line.to_string();
                let end_col = matched.end_col.to_string();
                let fields = [
                    path.as_ref(),
                    start_line.as_str(),
                    start_col.as_str(),
                    end_line.as_str(),
                    end_col.as_str(),
                    matched.snippet.as_str(),
                    matched.matched.as_str(),
                ];

                let row =
                    env.new_object_array(fields.len() as i32, &string_class, JObject::null())?;
                for (i, field) in fields.iter().enumerate() {
                    let value = env.new_string(*field)?;
                    env.set_object_array_element(&row, i as i32, value)?;
                }

                env.set_object_array_element(&outer, index, row)?;
                index += 1;
                Ok(())
            })?;
        }
    }

    Ok(outer.into_raw())
}

fn read_strings(env: &mut JNIEnv<'_>, array: &JObjectArray<'_>) -> Vec<String> {
    let len = env.get_array_length(array).unwrap_or(0);
    let mut out = Vec::with_capacity(len as usize);
    for i in 0..len {
        if let Ok(element) = env.get_object_array_element(array, i) {
            let string = JString::from(element);
            if let Ok(value) = env.get_string(&string) {
                out.push(value.into());
            };
        }
    }
    out
}
