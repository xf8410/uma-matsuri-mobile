# matsuri 手机版 App 双目录帧监听接线报告（2026-12-23）

> 任务 B：`xf8410/uma-matsuri-mobile` 已公开、正式版
> `engine-20261223-19775ec` 真引擎（用户真机打开等待新帧）。本轮更新
> App 同时监听双目录、最新帧去重、悬浮窗推荐，CI 出新 APK 正式
> release。本地不运行克隆仓代码，验证走 CI；推送前密钥扫描。

## 监听口径（与赛道存储目录统一）

- **优先**：`Android/media/jp.co.cygames.umamusume/hachimi/matsuri/`
  （游戏进程可写区，赛道存储统一目录）
- **其次**：`Download/uma_so/matsuri/`
- 前台服务 500ms 双目录轮询。最新帧选择：以 mtime 最新为准，
  **1.5s 窗口内视为同一批、hachimi 先行**；窗口外最新者先行，
  避免优先目录里的旧帧挡住 Download 的新帧。
- 候选文件：含 `frame` 或 `turn` 的 `.json`（如
  `frame-t{turn}-{seq}.json`、`game6356_turn40.json`）或
  `latest.json`；隐藏文件与 `.tmp` 半截文件排除。
- **去重**：内容 SHA-256，有界已见集（128 条）。双目录镜像同一帧、
  同内容重写、A/B 目录来回翻转都不重复喂引擎，会话不双推进。
  最新帧已处理时不回退处理更旧帧。
- **半截/坏帧**：读前后校验 length+mtime 稳定且 JSON 可解析才喂；
  不合格不标记已见、下一轮重试，且不挡次新好帧。
- 忙时不取帧（帧不被消费），算完下一轮直接取最新帧，不叠旧帧。
- 重置会话（新一局）时把当前最新帧标为已见基线，旧帧不重喂新会话。

## 悬浮窗 / 主界面

- 决策三行（推荐/第二候选分差/期望终局分或手写档明示/运气预警）
  追加**帧来源行**：`来源：hachimi/matsuri/frame-….json` 或
  `来源：Download/uma_so/matsuri/frame-….json`，真机一眼确认走的
  哪条目录。
- 悬浮窗等待态明示双目录；半透明黑底白字（游戏画面上可读）；
  无悬浮窗权限时不 addView 防崩，主界面引导授权、监听照常启动。
- 全部文件访问按钮文案更新为双帧目录（分区存储下直读
  `Android/media/<游戏包>/` 与 Download 均需此权限）。
- 版本 v0.3.0 / versionCode 3（真机可辨已装新版）。

## CI 证据

公开仓 `xf8410/uma-matsuri-mobile` main 两次推送：`407060c`
（双目录监听+单测+正式 release workflow）→ `76e6f1a`
（修注释通配符提前闭合 KDoc 致编译失败，首轮 CI
`51363902003` 在 compileDebugKotlin 失败、已定位修复）。
推送前密钥模式扫描 CLEAN；本地未运行克隆仓代码。

- **成功 run**：https://github.com/xf8410/uma-matsuri-mobile/actions/runs/51364796471
  （commit `76e6f1a`，双 job 全 success）。
- **回放一致性**：手写档严格逐帧对桌面 success（样本帧 turn40，
  同 `MOBILE-ENGINE-WIRING.md` 口径）。
- **新增单测** `FramePickTest`（CI `testDebugUnitTest` success）：
  窗口内优先目录先行、窗口外最新者胜过优先目录旧帧、同 mtime
  优先先行、镜像内容去重、已见集上限淘汰、候选文件名过滤。
- **双目录接线断言**：CI grep 两条目录路径在源码中 success。
- **APK**：`app-debug.apk` 7,770,239 字节，sha256
  `2eace794383f10e4ce7a1b3bbcb6cb7a31fff238c3db6a70779a62ef554b1330`。
- **正式 release**（prerelease=false，`/releases/latest` 即此版）：
  https://github.com/xf8410/uma-matsuri-mobile/releases/tag/app-20261223-76e6f1a
  下载：https://github.com/xf8410/uma-matsuri-mobile/releases/download/app-20261223-76e6f1a/app-debug.apk
  旧正式版 `engine-20261223-19775ec` 保留未动。

## 真机使用（用户当前等待新帧）

1. 装新 APK（v0.3.0）。debug 签名每轮 CI 生成：覆盖安装若报签名
   不一致，先卸载旧版再装，外部帧目录不受影响。
2. 开「全部文件访问」+「悬浮窗」权限，点「启动监听+悬浮窗」，
   悬浮窗显示等待新帧双目录即监听中。
3. 生产者往任一目录原子写帧即出推荐；来源行确认实际命中目录，
   优先期望 `hachimi/matsuri`。

## 如实未完 / 卡点

- **未真机验证新版**：双目录在 OPPO 分区存储下实际可读性
  （尤其 `Android/media/<游戏包>/hachimi/matsuri/` 需全部文件
  访问是否足够）、悬浮窗、保活、每回合耗时，待真机回读来源行确认。
- **生产者写帧未在本任务内**：so/hachimi 侧往
  `hachimi/matsuri/` 写帧的接线属生产者线；App 侧已双目录就绪，
  任一目录有帧即消费。
- 帧文件名若生产者改用不含 frame/turn 的命名（且非 latest.json），
  App 不会拾取，须同步改 `FrameNames`。
- 引擎许可证未确认（`umaai-next` 无 LICENSE、剧本仓
  CC BY-NC-SA 4.0），仓已公开，署名/许可待补。
- 搜索档决策一致性仍须完整帧；138 帧全量一致性未跑（同前报告）。
