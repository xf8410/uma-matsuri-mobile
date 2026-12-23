# matsuri 手机版真引擎接入报告（2026-12-23）

> 任务：把真决策引擎接入手机版（Rust 库交叉编译 / Android 骨架接线），
> CI 出新 APK 验证，帧回放对桌面推荐一致性检查。本地不运行克隆仓代码，
> 验证走 CI。口径纪律：评分三量不混、Pt×1.88 退役、turn 0 基
> （`MATSURI-MD-NOTES.md`）。

## 接了什么

- **Rust 决策库真接线**（`push/rust/matsuri-mobile/`，v0.2.0）：
  依赖 `matsuri-ai` + `matsuri-core` + `umaai`（CI checkout
  `xf8410/umaai-matsuri` PR#6 修复分支
  `fix/weird-ops-aptitude-20261223` + `umaai_next` 子模块到 `engine/`）。
  `init_engine(data_dir, search_n, threads)` 装配口径与桌面
  `matsuri-cli online` 一致：`Config::load_from_data_root`（无覆盖层）+
  `ensure_data` + `MatsuriData::load().with_card_skills(..)` +
  `MatsuriConfig::load(matsuri_config.toml, None)`，覆盖
  `search.search_n`；`search_n=0` 手写档、`>0` 搜索档。
  `handle_frame_json` 直调 `OnlineSession::handle_frame` 返回
  `json_payload` 原样；未初始化/帧错误/panic 一律 error JSON fail-closed。
  JNI 四接口 init/handleFrame/reset/lastError；reset 按原参数重建会话。
  搜索线程手机口径：大核数−2、上限 4（rayon 全局池只建一次）。
- **Android 接线**（v0.2.0 / versionCode 2）：CI 把引擎 `data/`
  （约 7.9MB）拷入 APK `assets/data` + `data-version.txt`（引擎仓@分支
  +SHA）；首启解到 `filesDir/data`，版本变重解。主界面档位按钮
  0/512/1024/2048（桌面默认 8192 是 24 线程口径，不照搬，真机实测后
  定版）、全部文件访问权限入口（读 `Download/uma_so/matsuri/`）、
  重置会话；决策 JSON 三行渲染（推荐/第二候选分差/期望终局分或手写档
  明示/运气预警），悬浮窗与主界面共用。监听服务计算前确保引擎就绪、
  后台线程算、忙时不叠帧。
- **回放一致性 harness**：`replay` bin（同一代码路径逐帧喂帧目录，
  turn 升序、同回合后缀序、会话不 reset）+ `tools/replay_compare.py`
  （手写档严格逐帧全等才过；搜索档只报动作一致率）。
  CI 双 job：`replay-consistency`（样本帧 turn40 对桌面
  `matsuri-cli online --replay --json`，手写严格 + 搜索 512 报告）
  → `build`（NDK 交叉编译 arm64 .so、JNI 导出符号检查、data 随包、
  assembleDebug、APK 内容清单、Release 附件）。

## CI 证据

私有仓 `xf8410/uma-matsuri-mobile` main，三次推送：
`90875b1`（真引擎接线）→ `9fdbc0e`（比对脚本修正）→ `19775ec`
（搜索档日志）。推送前密钥模式扫描 CLEAN；本地未运行克隆仓代码。

- **成功 run**：https://github.com/xf8410/uma-matsuri-mobile/actions/runs/51326236831
  （commit `19775ec`，双 job 全 success）。前一 run `51324719876`
  （`9fdbc0e`）亦全绿并出首个真引擎 APK。
- **回放一致性（样本帧 turn40，手写档严格）**：手机库与桌面
  `matsuri-cli` 同帧同决策——`action_index=0`、候选描述逐字全等
  （流镝稽古 572.2 为首选），候选分仅浮点末位差 ~1e-13
  （112.24944701750589 vs …587，跨构建 lto/codegen），比对容差
  相对 1e-9、动作/描述不容差。`decision=1 action_match=1 OK 逐帧一致`。
- **搜索档 512**：样本帧是片段（acts=1、缺追加键），两侧**同报**
  「所有存活候选动作的 rollout 均失败，搜索结果不可用」——失败行为
  一致，但不是决策一致性证据。搜索档决策一致性须完整帧（见未完）。
- **交叉编译**：`libmatsuri_mobile.so` 6.2MB，ELF ARM aarch64，
  JNI 四导出符号齐（nativeInit/nativeHandleFrame/nativeReset/
  nativeLastError）。引擎含 notify/rayon 默认特性，Android 编译通过。
- **APK**：`app-debug.apk` 7,770,175 字节，sha256
  `c2e18a814346141ab79f7f30244f0dc4a767e36f81c373dac9bcdb654576c36f`；
  包内 `.so` 3,959,800 字节 + `assets/data/` 14 文件 7.9MB +
  `data-version.txt`。下载（私有仓，须 Via 登录打开）：
  https://github.com/xf8410/uma-matsuri-mobile/releases/download/engine-20261223-19775ec/app-debug.apk
  Release 页：https://github.com/xf8410/uma-matsuri-mobile/releases/tag/engine-20261223-19775ec

## 如实未完 / 卡点

- **未真机验证**：APK 能否在游戏机装/开、悬浮窗、OPPO 保活、发热/
  帧率、每回合耗时四档实测，全部待真机（首测别用主号）。
- **so 写帧未接线**：探针 3.32.1 待真机，`Download/uma_so/matsuri/`
  还没有生产者；App 现在只能等帧/回放样本。文件桥分区存储真机验后定
  （现用全部文件访问，改 SAF 则撤权限）。
- **138 帧全量一致性未跑**：game6356 真帧不进仓（既定纪律），CI 只有
  样本帧 turn40 一帧。harness 已备：帧进 CI（私有仓决策待用户）或
  桌面生成基准后，用同一 `replay`+比对脚本即可跑全量；turn12/24/57
  三处奇怪操作回归集同理待全量帧。
- **引擎许可证未确认**：`umaai-project/umaai-next` 无 LICENSE 文件
  （2026-12-23 API 核实，main `1c3e95dd`）；剧本仓 CC BY-NC-SA 4.0。
  私有自用先行，公开发布前必须确认引擎许可并随附署名。
- **PR#6 基线旧**：修复分支基于上游 `8aa9f67`，上游已合 PR#24
  （400015106 归属、T57 剪枝与 PR#6 有冲突，见 `UPSTREAM-PR24.md`）。
  本次按任务口径接 PR#6 分支；workflow_dispatch 可传 `engine_ref`
  切分支，rebase 解冲突后切新头再验。
- **默认特性未剪**：`matsuri-core` 直依赖 rayon、`umaai` 默认
  file-channel(notify)+parallel，手机包内含文件监听依赖（未用）。
  剪特性需改剧本仓 Cargo 依赖声明，属上游改动，未在本轮做。
- UI 四页/悬浮窗拖动收起仍骨架；搜索档位数字待真机基准。
