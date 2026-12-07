"""评测脚本共用的工具。"""
import json
import re
from datetime import datetime
from pathlib import Path

from app.config import ROOT

EVAL_DIR = ROOT / "eval"
RUNS_DIR = EVAL_DIR / "runs"

_NORMALIZE = re.compile(r"[\s　，。、；：！？,.;:!?“”\"'（）()【】\[\]《》<>—\-]+")


def normalize(text: str) -> str:
    """去掉空白和标点后比较，避免换行、全半角标点差异导致误判。"""
    return _NORMALIZE.sub("", text or "").lower()


def evidence_hit(evidence: list[dict], chunk_texts: list[str]) -> bool:
    """任意一条证据原文出现在任意一个候选分块中，即视为命中。"""
    chunks = [normalize(t) for t in chunk_texts]
    for ev in evidence:
        quote = normalize(ev.get("quote", ""))
        if quote and any(quote in c for c in chunks):
            return True
    return False


def load_questions(path: Path, which: str) -> list[dict]:
    items = []
    for n, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        line = line.strip()
        if not line or line.startswith("//"):
            continue
        try:
            q = json.loads(line)
        except json.JSONDecodeError as e:
            raise SystemExit(f"{path.name} 第 {n} 行不是合法 JSON：{e}")
        if which == "all" or q.get("set") == which:
            items.append(q)
    return items


def new_run_dir(tag: str) -> Path:
    d = RUNS_DIR / f"{datetime.now():%Y%m%d-%H%M%S}-{tag}"
    d.mkdir(parents=True, exist_ok=True)
    return d
