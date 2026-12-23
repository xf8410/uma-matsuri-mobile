# uma-matsuri-mobile（私有冒烟仓）

matsuri 手机版骨架：Android(Kotlin) + Rust JNI cdylib，同机文件桥
`Download/uma_so/matsuri/`，悬浮窗显示推荐。决策本体待接
matsuri-ai `OnlineSession::handle_frame`（引擎子模块未拉取前
fail-closed 明示未接通，不冒充推荐）。

- `android/` App 骨架（arm64-v8a，minSdk 26 / target 34）
- `rust/matsuri-mobile/` JNI 三接口（init/handleFrame/reset）
- `tools/validate_frame.py` 帧校验器（自研零依赖）
- CI：`.github/workflows/android.yml` 交叉编译 .so + assembleDebug 出 APK artifact

上游 umaai-matsuri 为 CC BY-NC-SA 4.0；本仓只含自有骨架与文档，
不含上游代码与真帧数据。只读观察、外部建议，不发包、不自动操作游戏。
