# uma-matsuri-mobile

matsuri 手机版：Android(Kotlin) + Rust 真决策引擎，同机文件桥双目录
监听，悬浮窗显示推荐：

1. `Android/media/jp.co.cygames.umamusume/hachimi/matsuri/`（优先，
   与赛道存储目录统一）
2. `Download/uma_so/matsuri/`

最新帧为准（1.5s 窗口内优先目录先行，旧帧不挡新帧），同内容
SHA-256 去重（双目录镜像不重复喂引擎），悬浮窗/主界面带帧来源。
决策本体复用 matsuri-ai `OnlineSession::handle_frame`（CI checkout
`xf8410/umaai-matsuri` PR#6 修复分支 + `umaai_next` 子模块到 `engine/`，
本仓不含上游代码与真帧；`data/` 由 CI 拷入 APK assets）。

- `android/` App（arm64-v8a，minSdk 26 / target 34，v0.3.3）：首启解
  data 到私有目录、档位 0/512（默认）/1024/2048、普通悬浮窗渲染（推荐/第二分差/期望终局分/运气三笔账/冲高分概率，字段缺失明示暂无）、全部文件
  访问读双帧目录、悬浮窗权限守卫、自动开育成帧（App 调本机 so
  `/matsuri/status`→未开才 `/matsuri-on`，游戏没起每 3s 重试，状态行明示
  等待/active/written，不用手动开浏览器）、主界面「启动游戏」一键拉起
  日服本体（只拉起，不自动进剧本/不点训练）
- `rust/matsuri-mobile/` JNI 四接口（init/handleFrame/reset/lastError）
  + `replay` 回放一致性 bin
- `tools/validate_frame.py` 帧校验器；`tools/replay_compare.py` 回放比对
- `samples/frame-turn40.json` 样本帧（摘自上游 frame.rs 测试）
- CI：回放一致性（手写档严格逐帧对桌面）→ 帧选择/去重单测 →
  NDK 交叉编译 .so + assembleDebug 出 APK（正式 Release 附件）

口径：turn 0 基；期望终局分 t_n（八万级）与属性分不混；Pt×1.88 已退役。
上游 umaai-matsuri 为 CC BY-NC-SA 4.0；引擎仓 umaai-next 无 LICENSE
文件，署名/许可待确认。只读观察、外部建议，不发包、不自动操作游戏。
未真机验证前首测别用主号。debug 签名：覆盖安装若报签名不一致，
先卸载旧版（外部帧目录不受影响）。

## 排查日志（v0.3.7 起）

日志保存在手机 `Download/uma_so/matsuri/logs/matsuri-日期.log`（按日
分文件，单文件超 2MB 轮转、最多留 7 个）。记录 App 版本、搜索档位、
so 状态变化、每帧文件名/来源/耗时/推荐摘要、异常；不记帧全文与账号
信息。出问题把当天日志文件发出来即可排查。未给全部文件访问权限时
回退 App 内部目录，主界面状态行明示日志目录。

日志版 APK 以本仓 Latest Release 为准（v0.3.7）。
