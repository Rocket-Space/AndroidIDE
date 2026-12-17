use androidide_search_core::search;
use jni::objects::{JClass, JObject, JObjectArray, JString};
use jni::sys::jobjectArray;
use jni::JNIEnv;
use std::path::PathBuf;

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

fn run(
    env: &mut JNIEnv<'_>,
    dirs: &JObjectArray<'_>,
    exts: &JObjectArray<'_>,
    query: &JString<'_>,
) -> jni::errors::Result<jobjectArray> {
    let query: String = env.get_string(query)?.into();
    let dirs: Vec<PathBuf> = read_strings(env, dirs).into_iter().map(PathBuf::from).collect();
    let exts = read_strings(env, exts);
    let results = search(&dirs, &exts, &query);

    let string_class = env.find_class("java/lang/String")?;
    let total: usize = results.iter().map(|file| file.matches.len()).sum();
    let outer_class = env.find_class("java/lang/Object")?;
    let outer = env.new_object_array(total as i32, outer_class, JObject::null())?;

    let mut index = 0;
    for file in &results {
        for matched in &file.matches {
            let fields = [
                file.path.to_string_lossy().to_string(),
                matched.start_line.to_string(),
                matched.start_col.to_string(),
                matched.end_line.to_string(),
                matched.end_col.to_string(),
                matched.snippet.clone(),
                matched.matched.clone(),
            ];

            let row = env.new_object_array(fields.len() as i32, &string_class, JObject::null())?;
            for (i, field) in fields.iter().enumerate() {
                let value = env.new_string(field)?;
                env.set_object_array_element(&row, i as i32, value)?;
            }

            env.set_object_array_element(&outer, index, row)?;
            index += 1;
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
