//! matsuri-mobile：真决策引擎接线（JNI init / handle_frame / reset / last_error）。
//!
//! 决策本体复用 `matsuri_ai::OnlineSession::handle_frame(&str)`，不重写；
//! 装配口径与桌面 `matsuri-cli online` 一致：引擎配置 `ai_config.toml` +
//! 剧本配置 `matsuri_config.toml`（均在数据目录、无覆盖层），静态数据
//! `Data::init` + `MatsuriData::load().with_card_skills(..)`，
//! `search_n = 0` 手写档、`> 0` 搜索档（每候选 rollout 上限）。
//! 口径纪律：turn 0 基；期望终局分 t_n（八万级）与属性分 score（万级）
//! 不混；技能分两段凹模型（Pt×1.88 已退役，引擎内实现，本层不碰）。
//!
//! 未初始化 / 帧错误一律 fail-closed 返回 error JSON，绝不冒充推荐。

use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};

use anyhow::{Context, Result};
use jni::objects::{JObject, JString};
use jni::sys::{jboolean, jint, jstring};
use jni::JNIEnv;
use matsuri_ai::{OnlineSession, TrainerKind};
use matsuri_core::{MatsuriConfig, MatsuriData};

/// 档位：用户 2026-12-24 定版默认 8192 与电脑版同档，可降档。
pub const SEARCH_TIERS: [u32; 6] = [0, 512, 1024, 2048, 4096, 8192];
pub const DEFAULT_SEARCH_N: usize = 8192;
pub const TARGET_THREADS: usize = 8;

struct Engine {
    session: OnlineSession,
    data_dir: PathBuf,
    search_n: usize,
    threads: usize,
}

static ENGINE: Mutex<Option<Engine>> = Mutex::new(None);
static LAST_ERROR: Mutex<String> = Mutex::new(String::new());

fn set_last_error(msg: String) {
    if let Ok(mut slot) = LAST_ERROR.lock() {
        *slot = msg;
    }
}

/// 最近一次初始化 / 重置失败原因（成功后为空串）。
pub fn last_error() -> String {
    LAST_ERROR.lock().map(|s| s.clone()).unwrap_or_default()
}

/// 搜索线程：用户定 8 核运行，上限按设备核心数。
fn default_threads() -> usize {
    std::thread::available_parallelism()
        .map(|n| n.get().clamp(1, TARGET_THREADS))
        .unwrap_or(TARGET_THREADS)
}

/// 装配真引擎会话。`data_dir` 须含引擎 `data/` 全套文件
/// （ai_config.toml / matsuri_config.toml / cardDB.json / 权重 toml 等）。
/// `threads = 0` 用默认 8 核（上限设备核心数）；rayon 全局池只建一次，
/// 换档重建会话不换池。
pub fn init_engine(data_dir: &Path, search_n: usize, threads: usize) -> Result<()> {
    let threads = if threads == 0 {
        default_threads()
    } else {
        threads
    };
    // 全局池已建时 build_global 报错，忽略（沿用首次线程数）。
    let _ = rayon::ThreadPoolBuilder::new()
        .num_threads(threads)
        .build_global();

    let cfg = umaai::Config::load_from_data_root(data_dir, None)
        .context("载入引擎配置 ai_config.toml 失败")?;
    let static_data =
        matsuri_ai::session::ensure_data(data_dir).context("引擎静态数据初始化失败")?;
    let data = Arc::new(
        MatsuriData::load(data_dir)
            .context("载入剧本数据失败")?
            .with_card_skills(static_data),
    );
    let mut matsuri_cfg = MatsuriConfig::load(data_dir.join("matsuri_config.toml"), None)
        .context("载入剧本配置 matsuri_config.toml 失败")?;
    matsuri_cfg.search.search_n = search_n;
    matsuri_cfg.search.threads = threads;
    let kind = if search_n > 0 {
        TrainerKind::Search
    } else {
        TrainerKind::Hand
    };
    let session = OnlineSession::new(&cfg, data, matsuri_cfg, kind, false)
        .context("装配 OnlineSession 失败")?;

    let mut slot = ENGINE.lock().map_err(|_| anyhow::anyhow!("引擎锁中毒"))?;
    *slot = Some(Engine {
        session,
        data_dir: data_dir.to_path_buf(),
        search_n,
        threads,
    });
    set_last_error(String::new());
    Ok(())
}

/// 喂一帧 JSON 返回决策 JSON（`OnlineTurnOutput::json_payload` 原样）。
/// 未初始化 / 解析失败 / 引擎 panic 一律 error JSON，fail-closed。
pub fn handle_frame_json(frame_json: &str) -> String {
    let mut slot = match ENGINE.lock() {
        Ok(slot) => slot,
        Err(_) => return error_json("引擎锁中毒，请重启 App"),
    };
    let engine = match slot.as_mut() {
        Some(engine) => engine,
        None => return error_json("决策库未初始化（先调 nativeInit）"),
    };
    let result = catch_unwind(AssertUnwindSafe(|| engine.session.handle_frame(frame_json)));
    match result {
        Ok(Ok(output)) => output.json_payload().to_string(),
        Ok(Err(err)) => error_json(&format!("{err:#}")),
        Err(_) => error_json("引擎处理帧时 panic，已拦截；请重置会话"),
    }
}

/// 重置会话（新一局）：按原参数重建 OnlineSession，静态数据复用。
pub fn reset_engine() -> Result<()> {
    let (data_dir, search_n, threads) = {
        let slot = ENGINE.lock().map_err(|_| anyhow::anyhow!("引擎锁中毒"))?;
        match slot.as_ref() {
            Some(engine) => (
                engine.data_dir.clone(),
                engine.search_n,
                engine.threads,
            ),
            None => anyhow::bail!("决策库未初始化，无法重置"),
        }
    };
    init_engine(&data_dir, search_n, threads)
}

fn error_json(message: &str) -> String {
    matsuri_ai::error_payload(message).to_string()
}

fn jstring_to_string(env: &mut JNIEnv, value: &JString) -> String {
    env.get_string(value)
        .map(|s| s.into())
        .unwrap_or_default()
}

fn string_to_jstring(env: &mut JNIEnv, value: String) -> jstring {
    match env.new_string(value) {
        Ok(s) => s.into_raw(),
        Err(_) => JObject::null().into_raw(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_xf8410_matsuri_NativeBridge_nativeInit(
    mut env: JNIEnv,
    _this: JObject,
    data_dir: JString,
    search_n: jint,
) -> jboolean {
    let dir = jstring_to_string(&mut env, &data_dir);
    let search_n = usize::try_from(search_n).unwrap_or(0);
    match catch_unwind(AssertUnwindSafe(|| {
        init_engine(Path::new(&dir), search_n, 0)
    })) {
        Ok(Ok(())) => 1,
        Ok(Err(err)) => {
            set_last_error(format!("{err:#}"));
            0
        }
        Err(_) => {
            set_last_error("引擎初始化 panic，已拦截".to_string());
            0
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_xf8410_matsuri_NativeBridge_nativeHandleFrame(
    mut env: JNIEnv,
    _this: JObject,
    frame_json: JString,
) -> jstring {
    let frame = jstring_to_string(&mut env, &frame_json);
    let out = handle_frame_json(&frame);
    string_to_jstring(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_xf8410_matsuri_NativeBridge_nativeReset(
    _env: JNIEnv,
    _this: JObject,
) {
    if let Err(err) = reset_engine() {
        set_last_error(format!("{err:#}"));
    }
}

#[no_mangle]
pub extern "system" fn Java_com_xf8410_matsuri_NativeBridge_nativeLastError(
    mut env: JNIEnv,
    _this: JObject,
) -> jstring {
    string_to_jstring(&mut env, last_error())
}
