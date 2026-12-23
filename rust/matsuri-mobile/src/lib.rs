//! matsuri-mobile：JNI 三接口骨架（init / handle_frame / reset）。
//! 决策本体复用 matsuri_ai::OnlineSession::handle_frame(&str)，不重写；
//! 引擎 umaai_next 子模块未拉取、Android 交叉编译未冒烟前，handle_frame
//! fail-closed 明示未接通，绝不冒充推荐。CI 冒烟只验证 .so 能编、能装、能调。
use jni::objects::{JObject, JString};
use jni::sys::{jboolean, jint, jstring};
use jni::JNIEnv;

/// 档位（真机实测后定版）：手写0 / 快速1024 / 均衡2048 / 全力8192
pub const SEARCH_TIERS: [u32; 4] = [0, 1024, 2048, 8192];

/// 喂一帧 JSON 返回决策 JSON；库未接通时 fail-closed 明示。
pub fn handle_frame_stub(_frame_json: &str) -> String {
    "{\"error\":\"决策库未接通（等引擎交叉编译冒烟）\"}".to_string()
}

#[no_mangle]
pub extern "system" fn Java_com_xf8410_matsuri_NativeBridge_nativeInit(
    _env: JNIEnv,
    _this: JObject,
    _data_dir: JString,
    _search_n: jint,
) -> jboolean {
    // TODO: 装配 OnlineSession（data 目录、search_n 档位）；未接通返回 false 明示。
    0
}

#[no_mangle]
pub extern "system" fn Java_com_xf8410_matsuri_NativeBridge_nativeHandleFrame(
    mut env: JNIEnv,
    _this: JObject,
    frame_json: JString,
) -> jstring {
    let frame: String = env
        .get_string(&frame_json)
        .map(|s| s.into())
        .unwrap_or_default();
    let out = handle_frame_stub(&frame);
    match env.new_string(out) {
        Ok(s) => s.into_raw(),
        Err(_) => JObject::null().into_raw(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_xf8410_matsuri_NativeBridge_nativeReset(
    _env: JNIEnv,
    _this: JObject,
) {
    // TODO: 重置 OnlineSession 会话状态。
}
