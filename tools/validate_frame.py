#!/usr/bin/env python3
"""matsuri 手机版帧校验器（自研，零依赖）。

口径来源（只读实物）：
- repo/docs/online_protocol.md
- repo/crates/matsuri-ai/src/frame.rs（信封 + baseGameExtra）
- repo/crates/matsuri-core/src/game/festa.rs（FestaState 9 字段）

用法: python3 validate_frame.py <frame.json> [...]
退出码: 0=全部通过(可带警告) 1=有硬错误
硬错误 = matsuri-ai 会拒绝的帧（缺 festa / scenarioId!=15 / 类型坏到解析炸）。
警告 = 降级项（旧插件缺字段、trainLevelTotal 整组0、persons 不全等），UI 须标注。
"""
import json, sys

def check(path):
    errs, warns = [], []
    try:
        d = json.load(open(path, encoding="utf-8"))
    except Exception as e:
        return [f"JSON 解析失败: {e}"], warns
    festa, base = d.get("festa"), d.get("baseGame")
    if not isinstance(festa, dict):
        errs.append("缺 festa 段：不是骏大祭帧，matsuri-ai 拒绝计算")
        festa = {}
    if not isinstance(base, dict):
        errs.append("缺 baseGame 段")
        base = {}
    if base.get("scenarioId") != 15:
        errs.append(f"scenarioId={base.get('scenarioId')} != 15")
    # festa 9 字段
    acts = festa.get("acts") or []
    if len(acts) != 5:
        warns.append(f"festa.acts={len(acts)} 条（应 5 条 actType 1-5；样本片段可少）")
    for a in acts:
        if not (1 <= a.get("actType", 0) <= 5):
            errs.append(f"acts actType 越界: {a.get('actType')}")
    for k in ("campRemain", "assistSupportLeft", "checkPoints", "trainLevelTotal", "kensan"):
        if k not in festa:
            warns.append(f"festa.{k} 缺失=未知（≠0），还原层降级")
    tlt = festa.get("trainLevelTotal")
    if isinstance(tlt, list) and len(tlt) == 5 and all(v == 0 for v in tlt):
        warns.append("trainLevelTotal 整组0=本帧无有效训练等级（合宿/load/event/special 帧正常）")
    if festa.get("maxActLevel") not in (None, 10):
        warns.append(f"maxActLevel={festa.get('maxActLevel')}（真机恒10，核对来源）")
    # baseGame 关键字段
    turn = base.get("turn")
    if not isinstance(turn, int) or not (0 <= turn <= 77):
        errs.append(f"turn={turn} 应为 0 基 0-77")
    for k, n in (("fiveStatus",5),("fiveStatusLimit",5),("cardId",6),("trainLevelCount",5)):
        v = base.get(k)
        if not isinstance(v, list) or len(v) != n:
            errs.append(f"baseGame.{k} 应为 {n} 项数组，实得 {v!r:.60}")
    pd = base.get("personDistribution")
    if not (isinstance(pd, list) and len(pd) == 5 and all(isinstance(r,list) and len(r)==5 for r in pd)):
        errs.append("personDistribution 应为 5x5")
    elif all(v == -1 for r in pd for v in r):
        tr = base.get("training") or {}
        if any(any(x) for t in tr.values() for x in (t.get("lower",[]), t.get("upper",[]))):
            warns.append("stale_snapshot 矛盾帧：training 预览非零但人头全 -1，会被拦截")
    for k in ("charaEffects","properGround","properDistance","skillHints","storyId"):
        if k not in base:
            warns.append(f"baseGame.{k} 缺失（旧插件口径，优雅退化）")
    if base.get("source") not in ("load","command","event","special",None):
        warns.append(f"source={base.get('source')} 非已知四类")
    if base.get("islegal") is False:
        warns.append("islegal=false：插件侧本应静默不写此帧")
    return errs, warns

if __name__ == "__main__":
    bad = 0
    for p in sys.argv[1:]:
        e, w = check(p)
        print(f"== {p}: {'FAIL' if e else 'OK'} (错误{len(e)} 警告{len(w)})")
        [print("  E:", x) for x in e]; [print("  W:", x) for x in w]
        bad += bool(e)
    sys.exit(1 if bad or len(sys.argv) < 2 else 0)
