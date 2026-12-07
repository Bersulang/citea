"""解析回答中的 [n] 引用，只保留编号有效的来源。"""
import re

_REF = re.compile(r"\[(\d+(?:\s*[,，、]\s*\d+)*)\]")


def parse_citations(answer: str, source_count: int) -> list[int]:
    seen: list[int] = []
    for group in _REF.findall(answer):
        for n in re.split(r"\s*[,，、]\s*", group):
            ref = int(n)
            if 1 <= ref <= source_count and ref not in seen:
                seen.append(ref)
    return seen
