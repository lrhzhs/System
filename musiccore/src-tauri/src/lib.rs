//! Standalone MusicCore window. FocusForest registers the same plugin in its own app.

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .plugin(tauri_plugin_musiccore::init())
        .run(tauri::generate_context!())
        .expect("error while running MusicCore");
}
