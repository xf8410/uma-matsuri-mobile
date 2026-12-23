# 阶段0 帧对账（2026-12-23 开工）

用户已定：**App 装游戏那台手机，同机悬浮窗**。桥 = 约定目录文件桥
`Download/uma_so/matsuri/`，so 插件写帧、App 盯目录读帧算推荐，不用 18765、不联网。

## 证据来源（只读实物，未运行仓库代码）

- `repo/docs/online_protocol.md`：顶层 `{festa, baseGame}`、`scenarioId=15`、写出端点、特殊约定表
- `repo/crates/matsuri-ai/src/frame.rs`：信封解析 + 真机片段样本（turn 40，已摘到 `samples/frame-turn40.json`）
- `repo/crates/matsuri-core/src/game/festa.rs`：`FestaState` 9 字段、未知≠零判空口径
- `repo/crates/matsuri-ai/src/lib.rs`：`OnlineSession::handle_frame(&str)` 一帧一决策，lib 不落盘
- 校验器 `tools/validate_frame.py`（自研）已对样本实跑：OK，0 错误 6 警告（acts 片段 1 条 + 5 个旧插件缺字段）

## 字段对账表

### festa 段（9 字段，缺段整帧拒绝）

| 字段 | 口径 | so 侧来源（候选，待真机帧证实） | 缺失降级 |
|---|---|---|---|
| acts[5] actType/gauge/level/adviceId/fusionId | actType 1-5 不保证顺序；level 1 基；needGauge 恒5、outingGainLevel 只校验不进状态 | 育成响应剧本段演目数组 | 无降级，凑不齐停 |
| maxActLevel | 真机恒 10 | 常量写 10 | 写常量 |
| campRemain | Option，0=合宿结束，缺=未知 | 剧本段合宿剩余 | 缺=未知，UI 标注 |
| assistSupportLeft | Option，状态47有无 | chara_effect 含 47 推 | 缺=未知 |
| fatigueRecovery | 状态45有无 | chara_effect 含 45 推 | false |
| checkPoints[] | Option，scheduleId 1基，resultType 1成功/2大成功，0 含义待采样 | 剧本段発表会结果 | 缺=未知 |
| trainLevelTotal[5] | Option，整组0=本帧无有效等级 | 训练等级+発表会加成 | 整组0 按协议写 |
| kensan[5] | 追加稽古掷中 | 剧本段标记 | 缺=否 |
| persons[] targetId/actType/origin | 只含 actType>0；targetId 1-6 卡位、≥1000 神驹 chara_id；T0/T1 guest 占位 101-115；禁用 targetId-1 猜卡位（友人占位坑） | 剧本段人头表 | 无降级 |

### baseGame 段（引擎 parse_base_status，容忍未知键）

样本实见 33 键：scenarioId/umaId/turn(0基0-77)/vital/maxVital/motivation/
fiveStatus(未折半)/fiveStatusLimit/skillPt/skillScore/totalHints/trainLevelCount/
ptScoreRate/failureRateBias/isIll/isQieZhe/isAiJiao/zhongMaBlueCount/isRacing/
cardId[6]/persons[6]{personType,charaId,friendship}/personDistribution[5][5]/
lockedTrainingId(恒-1)/friendship_noncard_yayoi/reporter/friend_stage/
friend_outgoingUsed/playing_state/source(load|command|event|special)/
isAfterTraining(粘连不可单独判阶段)/single_mode_chara_id/islegal/
training{指令id:{failureRate,lower[7],upper[7]}}（表示值折半，G13 只验算不进决策）。

新插件追加键（缺=优雅退化）：charaEffects[]（1-6 病种序按文本库142，勿按位序推）、
properGround[草,泥]/properDistance[短,英,中,长]（1-8=G-S）、storyId、skillHints{skill_id:level}。

指令 ID 非顺序：101速/105耐/102力/103根/106智；稽古 5101-5105、転成 601-605 顺序。

## so 插件侧接法（722 已备资产）

- 捕获点挂既有响应反序列化观察者（DecompressResponse 722 RVA `0x98f8024`），
  不新增同址 hook；so 哈希门禁 `beb7a385…e271` 不过整体禁用（见 so 更新方案）。
- 写出时机照协议：load/start/exec_command + 8 正则端点；change_short_cut/
  finish_claw_crane 不写；islegal=false、festa=null、单选项中间态不写；同回合多帧加后缀。
- 原子写：先写 `*.tmp` 再改名 `frame-t{turn}-{seq}.json` 到 `Download/uma_so/matsuri/`；
  默认关、连续失败熔断、只写该目录、脱敏（不写账号标识）。
- 字段映射未证实项（真机首帧对账清单）：剧本段原始字段名与 festa 9 字段对应、
  personDistribution 人头 id 口径、training lower/upper 分层来源、playing_state 51 教诲窗。

## 验收口径（阶段0 出口）

1. 真机/回放一帧过 `validate_frame.py` 0 硬错误；
2. 同帧喂桌面 `handle_frame` 出决策（桌面侧由用户/群友跑，或 CI 跑，本机不运行仓库代码）；
3. 缺字段清单逐项有降级或补 hook 决定，不猜字段。

**当前卡点**：无真实骏大祭整局帧样本（只有 turn40 片段）。样本来源二选一：
桌面小黑板回放帧，或 so 探针真机首帧（小号）。拿到即跑校验器对账。
