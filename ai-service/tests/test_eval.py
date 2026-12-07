import csv

from eval.common import evidence_hit, load_questions
from eval.report import summarize
from app.config import ROOT
import pandas as pd


def test_evidence_hit_ignores_whitespace_and_punctuation():
    ev = [{"quote": "RDB 是快照持久化，AOF 记录每条写命令。"}]
    assert evidence_hit(ev, ["【第一章】\nRDB是快照持久化, AOF 记录每条\n写命令"])
    assert not evidence_hit(ev, ["Redis 是基于内存的数据库"])
    assert not evidence_hit([], ["任何内容"])


def test_example_questions_load():
    qs = load_questions(ROOT / "eval" / "questions.jsonl", "tune")
    assert {q["type"] for q in qs} == {"answerable", "no_evidence", "followup"}


def test_summary_rates():
    df = pd.DataFrame([
        {"mode": "vector", "type": "answerable", "status": "DONE", "latency_ms": 1000, "top5_hit": 1,
         "答案正确(1/0)": 1, "恰当拒答(1/0)": None},
        {"mode": "vector", "type": "answerable", "status": "DONE", "latency_ms": 3000, "top5_hit": 0,
         "答案正确(1/0)": 0, "恰当拒答(1/0)": None},
        {"mode": "vector", "type": "no_evidence", "status": "NO_EVIDENCE", "latency_ms": 500, "top5_hit": None,
         "答案正确(1/0)": None, "恰当拒答(1/0)": 1},
    ])
    s = summarize(df).iloc[0]
    assert s["Top-5 证据命中率"] == "1/2 = 50.0%"
    assert s["答案正确率"] == "1/2 = 50.0%"
    assert s["恰当拒答率"] == "1/1 = 100.0%"
