"""端到端性能测试：经由 Java 接口（浏览器 → Java → Python → 模型）发起请求。

分别在 1 / 3 / 5 个并发下连续请求，统计：
  端到端时延（Java 返回 done 的时间）中位数、P95，首字时延，失败率；
  首字时延同时记录 Python 端的 ttft_ms，二者之差即 Java 转发开销（技术方案 9.4 节）。

用法：
  uv run python -m eval.perf --kb-id 3 --username alice --password ****** --n 100 --concurrency 1,3,5
"""
import argparse
import asyncio
import csv
import json
import statistics
import time

import httpx

from app.config import get_settings
from eval.common import new_run_dir


async def login(client: httpx.AsyncClient, username: str, password: str) -> str:
    r = await client.post("/api/auth/login", json={"username": username, "password": password})
    r.raise_for_status()
    return r.json()["data"]["token"]


async def one(client: httpx.AsyncClient, session_id: int, question: str, mode: str) -> dict:
    start = time.perf_counter()
    first_token, done, error = None, None, None
    try:
        async with client.stream("POST", f"/api/sessions/{session_id}/chat",
                                 json={"question": question, "mode": mode},
                                 headers={"Accept": "text/event-stream"}) as resp:
            if resp.status_code != 200:
                error = f"HTTP {resp.status_code}"
            event = None
            async for line in resp.aiter_lines():
                if line.startswith("event:"):
                    event = line[6:].strip()
                elif line.startswith("data:"):
                    data = line[5:].strip()
                    if event == "token" and first_token is None:
                        first_token = time.perf_counter()
                    elif event == "done":
                        done = json.loads(data)
                    elif event == "error":
                        error = json.loads(data).get("message")
    except Exception as e:
        error = f"{type(e).__name__}: {e}"
    end = time.perf_counter()
    return {
        "ok": done is not None and error is None,
        "latency_ms": int((end - start) * 1000),
        "client_ttft_ms": int((first_token - start) * 1000) if first_token else "",
        "python_ttft_ms": (done or {}).get("ttft_ms") or "",
        "status": (done or {}).get("status", ""),
        "error": error or "",
    }


def pct(values: list[int], p: float) -> int:
    values = sorted(values)
    return values[min(len(values) - 1, int(round(p * (len(values) - 1))))] if values else 0


async def run_level(args, token: str, concurrency: int) -> list[dict]:
    headers = {"Authorization": f"Bearer {token}"}
    async with httpx.AsyncClient(base_url=args.base, headers=headers, timeout=180) as client:
        # 每个并发工作者使用独立会话，避免历史消息相互影响
        sessions = []
        for _ in range(concurrency):
            r = await client.post(f"/api/kbs/{args.kb_id}/sessions", json={"title": f"性能测试-{concurrency}并发"})
            sessions.append(r.json()["data"]["id"])
        queue: asyncio.Queue[int] = asyncio.Queue()
        for i in range(args.n):
            queue.put_nowait(i)
        results: list[dict] = []

        async def worker(sid: int):
            while not queue.empty():
                i = queue.get_nowait()
                r = await one(client, sid, args.question, args.mode)
                r.update(concurrency=concurrency, seq=i)
                results.append(r)
                print(f"[{concurrency}并发] #{i} {'OK' if r['ok'] else 'FAIL ' + r['error']} {r['latency_ms']}ms")

        await asyncio.gather(*(worker(s) for s in sessions))
        return results


async def main(args) -> None:
    async with httpx.AsyncClient(base_url=args.base, timeout=30) as c:
        token = await login(c, args.username, args.password)
    out = new_run_dir("perf")
    all_rows, summary = [], []
    for level in [int(x) for x in args.concurrency.split(",")]:
        rows = await run_level(args, token, level)
        all_rows += rows
        ok = [r for r in rows if r["ok"]]
        lat = [r["latency_ms"] for r in ok]
        ttft = [r["client_ttft_ms"] for r in ok if r["client_ttft_ms"] != ""]
        py_ttft = [r["python_ttft_ms"] for r in ok if r["python_ttft_ms"] != ""]
        summary.append({
            "并发数": level, "请求数": len(rows), "失败率": f"{(len(rows) - len(ok)) / len(rows):.1%}",
            "时延中位数(ms)": int(statistics.median(lat)) if lat else "-", "时延P95(ms)": pct(lat, 0.95),
            "首字中位数-浏览器端(ms)": int(statistics.median(ttft)) if ttft else "-",
            "首字中位数-Python端(ms)": int(statistics.median(py_ttft)) if py_ttft else "-",
        })
    with (out / "requests.csv").open("w", newline="", encoding="utf-8-sig") as f:
        w = csv.DictWriter(f, fieldnames=list(all_rows[0].keys()))
        w.writeheader()
        w.writerows(all_rows)
    with (out / "summary.csv").open("w", newline="", encoding="utf-8-sig") as f:
        w = csv.DictWriter(f, fieldnames=list(summary[0].keys()))
        w.writeheader()
        w.writerows(summary)
    (out / "config.json").write_text(json.dumps(vars(args) | {"password": "***"}, ensure_ascii=False, indent=2),
                                     encoding="utf-8")
    for s in summary:
        print(s)
    print(f"\n结果在 {out}")


if __name__ == "__main__":
    p = argparse.ArgumentParser(description="端到端性能测试（经由 Java 接口）")
    s = get_settings()
    p.add_argument("--base", default=f"http://{s.backend_host}:{s.backend_port}", help="默认取 .env 中的 BACKEND_HOST / BACKEND_PORT")
    p.add_argument("--kb-id", type=int, required=True)
    p.add_argument("--username", required=True)
    p.add_argument("--password", required=True)
    p.add_argument("--question", default="这份资料的主要内容是什么？")
    p.add_argument("--mode", default="vector")
    p.add_argument("--n", type=int, default=100, help="每个并发级别的请求总数")
    p.add_argument("--concurrency", default="1,3,5")
    asyncio.run(main(p.parse_args()))
