# matsuri 手机版下一步（2026-12-23）

## 1. 真帧对账：game6356 138 帧校验跑通

自研校验器 `tools/validate_frame.py`（零依赖，本地自有代码）对
`frames-game6356/game6356_turn*.json` 全量实跑：**138/138 OK，0 硬错误，
退出码 0**。警告共 149 条，只有三类，均为已知降级口径：

| 警告 | 条数 | 口径 |
|---|---:|---|
| `baseGame.storyId` 缺失 | 88 | 非事件帧本无 storyId；事件帧 50 帧 story/storyId 齐全 |
| `trainLevelTotal` 整组 0 | 60 | load/event/special/合宿帧无有效训练等级，协议口径 |
| stale_snapshot 矛盾帧 | 1 | turn0 首帧 training 预览非零但人头全 -1，应被拦截不决策 |

补充自写统计（同批 JSON 只读）：

- 回合 0–77 无缺回合；43 个回合有多帧（单回合最多 4 帧），同回合多帧是
  多决策面（event/command/special），不是重复记录，回放不可只取第一帧。
- `source` 分布：command 78 / event 50 / special 9 / load 1。
- festa 9 字段 138 帧全齐，acts 恒 5 条；追加键 charaEffects /
  properGround / properDistance / skillHints / lastAction 138 帧全有
  （新插件口径，比 turn40 旧片段完整）。
- baseGame 共 53 键（比对账表 33 键多出 LuckyCount、inheritGains、
  keyEvents、raceHistory、skillPtSpent 等新插件键，引擎容忍未知键）。
- 汇总文件：pack 自述 complete/normal_end/frameCount=138，
  pluginVersion 2026.12.3；ai-decision schema3、mode=search、
  expected=80531、firstTurn 0 / lastTurn 77。

结论：阶段 0 出口第 1 条（真帧过校验器 0 硬错误）**已达成**，且是整局
138 帧而非单帧。缺字段清单无新增阻塞项。

## 2. CI 交叉编译冒烟：APK 已出

私有仓新建：**https://github.com/xf8410/uma-matsuri-mobile**（private，
main，17 文件：android/ + rust/ + tools/ + 文档 + workflow；不含上游
repo 代码、不含真帧；推送前密钥/邮箱扫描 CLEAN）。

本次补齐的骨架缺口：

- Rust JNI 三接口真导出（jni 0.21）：nativeInit 返回 false、
  nativeHandleFrame 返回 fail-closed 错误 JSON、nativeReset 空实现；
  决策本体未接通前绝不冒充推荐。
- Manifest 补 `FOREGROUND_SERVICE_DATA_SYNC`（target 34 前台服务必需）；
  补 `android/gradle.properties` 的 `android.useAndroidX=true`。
- workflow `.github/workflows/android.yml`：JDK17 + runner 预装 SDK
  （sdkmanager 全路径）装 platform34/build-tools34/NDK 26.1，
  cargo-ndk 交叉编译 arm64 `.so`，Gradle 8.9 `assembleDebug`，
  APK 上传 artifact 并发 Release 附件。

CI 证据（成功 run）：
https://github.com/xf8410/uma-matsuri-mobile/actions/runs/51266318794
（commit `91cb5c7`，全步骤 success）。关键日志实物：
`libmatsuri_mobile.so` 486K、ELF ARM aarch64；`app-debug.apk` 2.3M。

APK 下载（私有仓，须登录 GitHub 的浏览器打开，如 Via）：
- Release 页：https://github.com/xf8410/uma-matsuri-mobile/releases/tag/smoke-20261223-91cb5c7
- 直链：https://github.com/xf8410/uma-matsuri-mobile/releases/download/smoke-20261223-91cb5c7/app-debug.apk
- 大小 2,399,408 字节，sha256
  `94070b854020510b0a9c59d4a1439fecbd48f5b62d6b784413002eac4f0cf47e`

冒烟过程卡点（已逐个修掉，留档防重踩）：setup-android@v3 在新 runner
上 `sdkmanager tools` 失败→改用预装 SDK；sdkmanager 不在 PATH→find
全路径；cargo-ndk 须在 crate 目录内跑；`env.ANDROID_HOME` 上下文为空
→脚本内 export；缺 useAndroidX→checkDebugAarMetadata 失败；
**artifact 存储配额已满**（账号级，6–12 小时重算）→APK 改发 Release
附件，artifact 步保留 continue-on-error。

APK 现状如实说：能装、能开、悬浮窗/监听骨架在，`.so` 能加载调用；
但决策库是 stub，喂帧只回「决策库未接通」。**还不是能用的推荐器。**

## 3. 回放逐帧对桌面口径（说明，未执行）

帧包内**没有 AI 推荐/候选分字段**（只有实际状态与 lastAction），
ai-decision 只有终局 expected 与逐回合 luck 汇总。所以「逐帧对桌面」
不能拿帧包直接比，必须先在桌面或 CI 侧用同一批帧重跑
`OnlineSession::handle_frame` 生成逐帧基准（本机不运行仓库代码）。

口径定版如下，执行时照此对账：

1. **输入序**：138 帧按文件名 turn 升序、同回合后缀序逐帧喂入同一
   会话（会话有状态，中途不 reset）；turn0 stale 帧应被拦截，
   基准与手机两侧拦截行为一致才算对。
2. **同配置**：两侧同 data 版本、同 search_n 档位。先手写档
   （search_n=0，确定性）要求推荐动作逐帧**完全一致**；
   搜索档（512/1024/2048/8192）是采样估值，只比动作一致率与
   候选分差分布，不要求逐分相等，线程数差异也须记录。
3. **比对字段**：每帧记录 turn/source/帧哈希/推荐动作 id/候选表
   （动作+分）/期望分 t_n/运气。分数口径按 MATSURI-MD-NOTES：
   t_n 八万级期望终局分是判据，score 万级属性分不作判据，
   regret 带 CI、跨零算噪声内命中。
4. **已知坑**：isAfterTraining 粘连不单独判阶段；training 预览是
   表示值（≥1200 折半）只验算不进决策；指令 ID 非顺序
   （101速/105耐/102力/103根/106智）；trainLevelTotal 整组 0
   不是等级为零；教诲分配看下一帧 slots 变化。
5. **回归样本**：game6356 的 turn12（201 放根）、turn24（501 放智）、
   turn57（近满选回体）三处已知奇怪操作，修复后回放应不再出现，
   作为手机端与桌面端共同回归集。

## 4. 卡点与下一步（按序）

1. **决策本体未接**：引擎 umaai_next 子模块未拉取、许可证未确认；
   matsuri-ai 依赖行仍注释。下一步在 CI 里拉子模块做
   `default-features=false` 交叉编译冒烟，不过则停在该层汇报。
2. **data 未随包**：data/ 约 7.9MB 未进 assets、首启解压未写。
3. **文件桥权限**：target 34 分区存储下 App 直读
   `/sdcard/Download/uma_so/matsuri/` 大概率读不到，须 SAF 授权目录
   或 MANAGE_EXTERNAL_STORAGE，真机验后定；so 插件写帧也未接线。
4. **真机未验**：APK 未在游戏机安装验证（悬浮窗、OPPO 保活、
   通知权限、发热/帧率）；首测别用主号。
5. artifact 配额满：短期 APK 走 Release 附件；旧 artifact 清理后恢复。

边界不变：不推上游、不合高风险 main、只读观察+外部建议、
不发包不自动操作；上游 CC BY-NC-SA 4.0，公开发布前确认引擎许可证。
