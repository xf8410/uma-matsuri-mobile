# matsuri 手机版进度（2026-12-23 开工第一步）

用户已定：装游戏那台手机，同机悬浮窗；桥=约定目录 `Download/uma_so/matsuri/` 文件桥，不用18765。

## 已完成
- 阶段0 帧对账表：FRAME-RECONCILIATION.md（festa 9字段 + baseGame 33键 + 追加键 + so接法 + 未证实清单）
- 样本帧 samples/frame-turn40.json（真机片段摘自 frame.rs 测试）+ tools/validate_frame.py 实跑 OK（0错误6警告）
- Android 骨架 android/：MainActivity / FrameWatchService(前台轮询) / OverlayService(悬浮窗) /
  FrameStore+NativeBridge(约定目录去重/JNI三接口，.so未装明示) / Manifest权限
- Rust 骨架 rust/matsuri-mobile/：cdylib + 档位常量 + fail-closed stub，依赖行待 CI 接

## 未完成 / 卡点
- 无真实骏大祭整局帧样本：等桌面小黑板回放帧，或 so 探针真机首帧（小号）
- 引擎 umaai_next 子模块未拉取，Android 交叉编译未冒烟；本机不运行仓库代码，走 CI 出 APK
- so 插件 matsuri 帧写出未接线（捕获点/哈希门禁已备，字段映射待首帧对账）
- UI 四页/悬浮窗三行排版为骨架，搜索档位数字待真机实测

## 下一步（按序）
1. 拿一帧真样本跑校验器对账 -> 2. CI 交叉编译冒烟 -> 3. 回放帧逐帧对桌面 ->
4. so 写帧 + 小号真机一局（延迟/闪退/发热/帧率）
