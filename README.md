# uma-matsuri-mobile（私有仓）

matsuri 手机版：Android(Kotlin) + Rust 真决策引擎，同机文件桥
`Download/uma_so/matsuri/`，悬浮窗显示推荐。决策本体复用
matsuri-ai `OnlineSession::handle_frame`（CI checkout
`xf8410/umaai-matsuri` PR#6 修复分支 + `umaai_next` 子模块到 `engine/`，
本仓不含上游代码与真帧；`data/` 由 CI 拷入 APK assets）。

- `android/` App（arm64-v8a，minSdk 26 / target 34）：首启解 data 到私有
  目录、档位 0/512/1024/2048、决策三行渲染、全部文件访问读帧目录
- `rust/matsuri-mobile/` JNI 四接口（init/handleFrame/reset/lastError）
  + `replay` 回放一致性 bin
- `tools/validate_frame.py` 帧校验器；`tools/replay_compare.py` 回放比对
- `samples/frame-turn40.json` 样本帧（摘自上游 frame.rs 测试）
- CI：回放一致性（手写档严格逐帧对桌面）→ NDK 交叉编译 .so +
  assembleDebug 出 APK（Release 附件）

口径：turn 0 基；期望终局分 t_n（八万级）与属性分不混；Pt×1.88 已退役。
上游 umaai-matsuri 为 CC BY-NC-SA 4.0；引擎仓 umaai-next 无 LICENSE
文件，公开发布前须确认。只读观察、外部建议，不发包、不自动操作游戏。
未真机验证前首测别用主号。
