#!/usr/bin/env python3
"""帧回放一致性比对：手机决策库 replay 输出 vs 桌面 matsuri-cli 基准。

口径（MOBILE-NEXT.md §3 定版）：
- 手写档 search_n=0 确定性：推荐动作逐帧完全一致（turn/action_index/
  candidate_descriptions/candidate_scores 全等），不一致即失败退出 1。
- 搜索档是采样估值：只报动作一致率与候选分差，--report-only 时不失败。
- 分数口径：期望终局分 t_n（八万级，scenario_extra.expected_score）是判据；
  属性分 score（万级）不作判据；手写档 score=0 表示无搜索分。
- turn 0 基；同回合多帧是多决策面，按序逐帧比，不取第一帧。

用法: replay_compare.py <mobile.jsonl> <desktop.jsonl> [--report-only]
mobile 每行 {"file":..., "payload":{...}}；desktop 每行 payload 本体
（首行 connected 握手自动跳过）。
"""
import json
import sys


def load_mobile(path):
    rows = []
    for line in open(path, encoding="utf-8"):
        line = line.strip()
        if line:
            rows.append(json.loads(line)["payload"])
    return rows


def load_desktop(path):
    rows = []
    for line in open(path, encoding="utf-8"):
        line = line.strip()
        if not line:
            continue
        payload = json.loads(line)
        if payload.get("event") == "connected":
            continue
        rows.append(payload)
    return rows


def main():
    report_only = "--report-only" in sys.argv
    mobile = load_mobile(sys.argv[1])
    desktop = load_desktop(sys.argv[2])
    print(f"mobile={len(mobile)} desktop={len(desktop)}")
    if len(mobile) != len(desktop):
        print("FAIL 帧数不一致")
        return 0 if report_only else 1

    mismatches = []
    decisions = 0
    action_match = 0
    for i, (m, d) in enumerate(zip(mobile, desktop)):
        if m.get("type") != d.get("type") or m.get("turn") != d.get("turn"):
            mismatches.append((i, "type/turn", m.get("type"), d.get("type"),
                               m.get("turn"), d.get("turn")))
            continue
        if m.get("type") != "decision":
            continue
        decisions += 1
        if m.get("action_index") == d.get("action_index"):
            action_match += 1
        for field in ("action_index", "candidate_descriptions"):
            if m.get(field) != d.get(field):
                mismatches.append((i, field, m.get(field), d.get(field),
                                   m.get("turn"), d.get("turn")))
        # 候选分跨构建浮点末位可差 ~1e-13（lto/codegen），相对容差 1e-9；
        # 动作与描述仍须逐字全等，容差不掩盖决策差异。
        ms, ds = m.get("candidate_scores") or [], d.get("candidate_scores") or []
        if len(ms) != len(ds) or any(
            (a is None) != (b is None)
            or (a is not None and abs(a - b) > 1e-9 * max(1.0, abs(b)))
            for a, b in zip(ms, ds)
        ):
            mismatches.append((i, "candidate_scores", ms, ds,
                               m.get("turn"), d.get("turn")))

    print(f"decision={decisions} action_match={action_match}"
          f" ({(action_match / decisions * 100 if decisions else 0):.1f}%)")
    for row in mismatches[:20]:
        print("MISMATCH", row)
    if decisions == 0:
        print("FAIL 无 decision 帧（样本帧未出决策，一致性无意义）")
        return 0 if report_only else 1
    if mismatches:
        print(f"FAIL {len(mismatches)} 处不一致")
        return 0 if report_only else 1
    print("OK 逐帧一致")
    return 0


if __name__ == "__main__":
    sys.exit(main())
