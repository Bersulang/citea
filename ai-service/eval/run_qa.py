"""问答对照实验（技术方案 11.2 节）。

直接调用 rag/pipeline.py（与线上问答同一套代码，只是不经过 Java、不保存消息），
对同一题集分别以 vector / bm25 / none 三种模式运行，输出到 eval/runs/<时间>-qa/：
  config.json  运行条件（模型实际版本、温度、分块参数、Top-K、阈值……）
  results.csv  每题结果；“答案正确 / 恰当拒答 / 评分理由”三列留给人工在 Excel 中填写

用法（在 ai-service 目录下）：
  uv run python -m eval.run_qa --kb-id 3 --set tune --modes vector,bm25,none
"""
import argparse
import asyncio
import csv
import json
import platform
from collections import defaultdict
from pathlib import Path

from app import db
from app.config import get_settings
from app.rag.pipeline import ChatRequest, HistoryMessage, run
from app.retrieval.bm25 import TOKENIZER
from eval.common import EVAL_DIR, evidence_hit, load_questions, new_run_dir

FIELDS = [
    "id", "set", "type", "group", "turn", "mode", "question", "rewritten_query", "reference", "evidence",
    "top5_hit", "status", "answer", "citations", "sources", "latency_ms", "ttft_ms",
    "prompt_tokens", "completion_tokens", "model", "error",
    "答案正确(1/0)", "恰当拒答(1/0)", "评分理由",
]


async def chunk_texts(ids: list[int]) -> dict[int, str]:
    if not ids:
        return {}
    async with db.pool().connection() as conn:
        cur = await conn.execute("SELECT id, content FROM doc_chunk WHERE id = ANY(%s)", (ids,))
        return {r["id"]: r["content"] for r in await cur.fetchall()}


async def ask(kb_id: int, q: dict, history: list[HistoryMessage], mode: str, args) -> dict:
    req = ChatRequest(kb_id=kb_id, question=q["question"], history=history, mode=mode,
                      top_k=args.top_k, threshold=args.threshold, temperature=0)
    row = {k: "" for k in FIELDS}
    row.update(id=q["id"], set=q.get("set", ""), type=q["type"], group=q.get("group") or "",
               turn=q.get("turn", 1), mode=mode, question=q["question"],
               reference=q.get("reference", ""), evidence=json.dumps(q.get("evidence", []), ensure_ascii=False))
    answer, sources = [], []
    try:
        async for ev in run(req):
            data = ev["data"]
            if ev["event"] == "meta":
                row["rewritten_query"] = data["rewritten_query"] or ""
                sources = data["sources"]
            elif ev["event"] == "token":
                answer.append(data["text"])
            elif ev["event"] == "done":
                usage = data.get("usage") or {}
                row.update(status=data["status"], citations=",".join(map(str, data["citations"])),
                           latency_ms=data["latency_ms"], ttft_ms=data.get("ttft_ms") or "",
                           prompt_tokens=usage.get("prompt_tokens") or "",
                           completion_tokens=usage.get("completion_tokens") or "", model=data.get("model") or "")
    except Exception as e:  # 单题失败不影响整体，记录后继续
        row.update(status="ERROR", error=f"{type(e).__name__}: {e}")
    row["answer"] = "".join(answer)
    row["sources"] = " ; ".join(f"[{s['ref_no']}]{s['doc_name']}#{s['chunk_index'] + 1}({s['score']})" for s in sources)
    if q["type"] in ("answerable", "followup") and mode != "none":
        texts = await chunk_texts([s["chunk_id"] for s in sources[:5]])
        row["top5_hit"] = int(evidence_hit(q.get("evidence", []), list(texts.values())))
    return row


async def main(args) -> None:
    s = get_settings()
    questions = load_questions(Path(args.questions), args.set)
    if not questions:
        raise SystemExit("没有找到题目，请检查 --questions 和 --set")
    modes = [m.strip() for m in args.modes.split(",") if m.strip()]

    # 追问题按 group 组成对话脚本，按 turn 顺序执行；独立题各自新开会话
    scripts: dict[str, list[dict]] = defaultdict(list)
    for q in questions:
        scripts[q.get("group") or q["id"]].append(q)
    for items in scripts.values():
        items.sort(key=lambda x: x.get("turn", 1))

    out = new_run_dir("qa")
    config = {
        "kb_id": args.kb_id, "set": args.set, "modes": modes, "question_count": len(questions),
        "llm_base_url": s.llm_base_url, "llm_model": s.llm_model, "temperature": 0, "max_tokens": s.llm_max_tokens,
        "llm_extra_body": s.llm_extra_body,
        "embedding_model": s.embedding_model, "embedding_dim": s.embedding_dim,
        "chunk_size": s.chunk_size, "chunk_overlap": s.chunk_overlap,
        "top_k": args.top_k or s.retrieval_top_k, "score_threshold": s.score_threshold if args.threshold is None else args.threshold,
        "bm25_tokenizer": TOKENIZER, "python": platform.python_version(), "platform": platform.platform(),
        "note": "chunk_size / chunk_overlap 以入库时为准；修改后需在系统中重建索引再评测",
    }

    await db.open_pool()
    rows = []
    try:
        for mode in modes:
            for key, items in scripts.items():
                history: list[HistoryMessage] = []
                for q in items:
                    row = await ask(args.kb_id, q, history, mode, args)
                    rows.append(row)
                    print(f"[{mode}] {q['id']} {row['status']} hit={row['top5_hit']} {row['latency_ms']}ms")
                    history += [HistoryMessage(role="user", content=q["question"]),
                                HistoryMessage(role="assistant", content=row["answer"])]
    finally:
        await db.close_pool()

    models = sorted({r["model"] for r in rows if r["model"]})
    config["llm_model_versions_returned"] = models
    (out / "config.json").write_text(json.dumps(config, ensure_ascii=False, indent=2), encoding="utf-8")
    with (out / "results.csv").open("w", newline="", encoding="utf-8-sig") as f:  # utf-8-sig：Excel 直接打开不乱码
        w = csv.DictWriter(f, fieldnames=FIELDS)
        w.writeheader()
        w.writerows(rows)
    print(f"\n完成 {len(rows)} 条，结果在 {out}\n请在 Excel 中填写人工评分列，然后运行：uv run python -m eval.report {out}")


if __name__ == "__main__":
    p = argparse.ArgumentParser(description="问答对照实验")
    p.add_argument("--kb-id", type=int, required=True, help="存放测试文档的知识库 ID")
    p.add_argument("--set", default="tune", choices=["tune", "test", "all"])
    p.add_argument("--modes", default="vector,bm25,none")
    p.add_argument("--questions", default=str(EVAL_DIR / "questions.jsonl"))
    p.add_argument("--top-k", type=int, default=None)
    p.add_argument("--threshold", type=float, default=None)
    asyncio.run(main(p.parse_args()))
