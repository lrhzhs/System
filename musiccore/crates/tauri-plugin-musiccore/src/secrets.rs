//! Where secrets (YouTube refresh token, Nextcloud app password) live between runs.
//!
//! * Windows: Credential Manager, one generic credential per secret ("MusicCore / <key>").
//! * Android: encrypted with an AES key held by the Android Keystore; only the ciphertext is
//!   kept in the app's private preferences (Kotlin `secretPut` / `secretGet` / `secretDelete`).
//! * Other systems: memory only, forgotten when the app closes (the UI says so).

use std::sync::Mutex;

use crate::Result;

/// One secret.
pub trait SecretStore: Send + Sync {
    fn get(&self) -> Option<String>;
    fn set(&self, value: &str) -> Result<()>;
    fn delete(&self);
    /// Kept by the operating system's protected storage (survives restarts).
    fn secure(&self) -> bool;
}

/// Memory only: forgotten on exit.
#[derive(Default)]
pub struct MemoryStore(Mutex<Option<String>>);

impl SecretStore for MemoryStore {
    fn get(&self) -> Option<String> {
        self.0.lock().unwrap_or_else(|e| e.into_inner()).clone()
    }
    fn set(&self, value: &str) -> Result<()> {
        *self.0.lock().unwrap_or_else(|e| e.into_inner()) = Some(value.into());
        Ok(())
    }
    fn delete(&self) {
        *self.0.lock().unwrap_or_else(|e| e.into_inner()) = None;
    }
    fn secure(&self) -> bool {
        false
    }
}

/// Windows Credential Manager.
#[cfg(windows)]
pub struct WindowsStore {
    entry: keyring_core::Entry,
}

#[cfg(windows)]
impl WindowsStore {
    pub fn open(key: &str) -> Option<Self> {
        let store: std::sync::Arc<keyring_core::CredentialStore> = windows_native_keyring_store::Store::new().ok()?;
        let entry = keyring_core::Entry::new_in_store(&store, "MusicCore", key).ok()?;
        Some(Self { entry })
    }
}

#[cfg(windows)]
impl SecretStore for WindowsStore {
    fn get(&self) -> Option<String> {
        self.entry.get_password().ok()
    }
    fn set(&self, value: &str) -> Result<()> {
        self.entry.set_password(value).map_err(|e| crate::Error::Other(format!("credential manager: {e}")))
    }
    fn delete(&self) {
        let _ = self.entry.delete_credential();
    }
    fn secure(&self) -> bool {
        true
    }
}

/// Android Keystore, through the plugin's Kotlin side.
#[cfg(target_os = "android")]
pub struct AndroidStore<R: tauri::Runtime> {
    pub handle: tauri::plugin::PluginHandle<R>,
    pub key: String,
}

#[cfg(target_os = "android")]
impl<R: tauri::Runtime> SecretStore for AndroidStore<R> {
    fn get(&self) -> Option<String> {
        #[derive(serde::Deserialize)]
        struct V {
            value: Option<String>,
        }
        self.handle.run_mobile_plugin::<V>("secretGet", serde_json::json!({ "key": self.key })).ok().and_then(|v| v.value)
    }
    fn set(&self, value: &str) -> Result<()> {
        self.handle.run_mobile_plugin::<serde_json::Value>("secretPut", serde_json::json!({ "key": self.key, "value": value }))?;
        Ok(())
    }
    fn delete(&self) {
        let _ = self.handle.run_mobile_plugin::<serde_json::Value>("secretDelete", serde_json::json!({ "key": self.key }));
    }
    fn secure(&self) -> bool {
        true
    }
}

/// The best desktop store for a secret (Android builds its store from the plugin handle).
#[cfg_attr(target_os = "android", allow(dead_code))]
pub fn desktop_store(_key: &str) -> Box<dyn SecretStore> {
    #[cfg(windows)]
    if let Some(s) = WindowsStore::open(_key) {
        return Box::new(s);
    }
    Box::new(MemoryStore::default())
}
