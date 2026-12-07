"""汇总指标（技术方案 11.2、开题报告“评价标准”）。

  Top-5 证据命中率 = 前 5 个候选块含标注证据的独立可回答题数 / 独立可回答题数
  答案正确率       = 人工判定正确的独立可回答题数 / 独立可回答题数
  恰当拒答率       = 人工判定恰当拒答的无依据题数 / 无依据题数
追问题单独统计，不混入上述分母。同时给出端到端时延中位数、P95 和失败率。

用法：uv run python -m eval.report ../eval/runs/<运行目录>
"""
import sys
from pathlib import Path

import pandas as pd


def rate(num: int, den: int) -> str:
    return f"{num}/{den} = {num / den:.1%}" if den else "-"


def summarize(df: pd.DataFrame) -> pd.DataFrame:
    rows = []
    for mode, g in df.groupby("mode", sort=False):
        ans = g[g["type"] == "answerable"]
        noev = g[g["type"] == "no_evidence"]
        fol = g[g["type"] == "followup"]
        ok = g[g["status"] != "ERROR"]
        lat = pd.to_numeric(ok["latency_ms"], errors="coerce").dropna()
        correct = pd.to_numeric(ans["答案正确(1/0)"], errors="coerce")
        refuse = pd.to_numeric(noev["恰当拒答(1/0)"], errors="coerce")
        fol_correct = pd.to_numeric(fol["答案正确(1/0)"], errors="coerce")
        hit = pd.to_numeric(ans["top5_hit"], errors="coerce")
        rows.append({
            "检索方式": mode,
            "Top-5 证据命中率": rate(int(hit.sum()), len(ans)) if mode != "none" else "-",
            "答案正确率": rate(int(correct.sum()), len(ans)) + ("" if correct.notna().all() else "（有未评分）"),
            "恰当拒答率": rate(int(refuse.sum()), len(noev)) + ("" if refuse.notna().all() else "（有未评分）"),
            "追问正确率": rate(int(fol_correct.sum()), len(fol)),
            "时延中位数(ms)": int(lat.median()) if len(lat) else "-",
            "时延 P95(ms)": int(lat.quantile(0.95)) if len(lat) else "-",
            "失败率": rate(int((g["status"] == "ERROR").sum()), len(g)),
        })
    return pd.DataFrame(rows)


def main() -> None:
    if len(sys.argv) < 2:
        raise SystemExit("用法：uv run python -m eval.report <运行目录>")
    run_dir = Path(sys.argv[1])
    df = pd.read_csv(run_dir / "results.csv", encoding="utf-8-sig", dtype={"group": str})
    summary = summarize(df)
    summary.to_csv(run_dir / "summary.csv", index=False, encoding="utf-8-sig")
    (run_dir / "summary.md").write_text(summary.to_markdown(index=False), encoding="utf-8")
    print(summary.to_string(index=False))
    print(f"\n已写入 {run_dir / 'summary.csv'} 和 summary.md")


if __name__ == "__main__":
    main()
