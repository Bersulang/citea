"""中文结构分块（技术方案 9.1 节）。

1. 按标题划分小节，不跨小节合并；
2. 小节正文用 LangChain RecursiveCharacterTextSplitter 按中文标点切分，带重叠；
3. 表格单独成块，每行写成“列名: 值”，块内自带表头信息；
4. 每块正文前加标题路径，例如【第二章 > 2.1 安装】。
"""
from __future__ import annotations

from dataclasses import dataclass, field
from typing import Literal

from langchain_text_splitters import RecursiveCharacterTextSplitter
from pydantic import BaseModel

SEPARATORS = ["\n\n", "\n", "。", "！", "？", "；", "，", " ", ""]


class Block(BaseModel):
    idx: int
    type: Literal["HEADING", "PARAGRAPH", "TABLE"]
    level: int | None = None
    text: str | None = None
    rows: list[list[str]] | None = None


@dataclass
class Chunk:
    index: int
    content: str          # 送去向量化和展示的全文（含标题路径前缀）
    heading_path: str
    source_type: str      # PARAGRAPH / TABLE
    start_block: int
    end_block: int
    char_count: int       # 正文字数（不含前缀）


@dataclass
class _Section:
    heading_path: str
    paragraphs: list[tuple[int, str]] = field(default_factory=list)


def _prefix(heading_path: str) -> str:
    return f"【{heading_path}】\n" if heading_path else ""


def split_blocks(blocks: list[Block], chunk_size: int, chunk_overlap: int) -> list[Chunk]:
    splitter = RecursiveCharacterTextSplitter(
        chunk_size=chunk_size,
        chunk_overlap=chunk_overlap,
        separators=SEPARATORS,
        keep_separator="end",
        add_start_index=True,
        strip_whitespace=True,
    )
    chunks: list[Chunk] = []
    stack: list[tuple[int, str]] = []  # (level, 标题)
    section = _Section("")

    def heading_path() -> str:
        return " > ".join(t for _, t in stack)

    def flush() -> None:
        nonlocal section
        if section.paragraphs:
            chunks.extend(_split_section(section, splitter, start_index=len(chunks)))
        section = _Section(heading_path())

    for b in sorted(blocks, key=lambda x: x.idx):
        if b.type == "HEADING" and b.text:
            flush()
            level = b.level or 1
            while stack and stack[-1][0] >= level:
                stack.pop()
            stack.append((level, b.text.strip()))
            section = _Section(heading_path())
        elif b.type == "PARAGRAPH" and b.text and b.text.strip():
            section.paragraphs.append((b.idx, b.text.strip()))
        elif b.type == "TABLE" and b.rows:
            flush()
            chunks.extend(_split_table(b, heading_path(), chunk_size, start_index=len(chunks)))
    flush()
    return chunks


def _split_section(section: _Section, splitter: RecursiveCharacterTextSplitter,
                   start_index: int) -> list[Chunk]:
    # 记录每个段落在拼接文本中的起止位置，用来把分块映射回原文块号
    joined, spans, pos = [], [], 0
    for idx, text in section.paragraphs:
        spans.append((pos, pos + len(text), idx))
        joined.append(text)
        pos += len(text) + 2
    full = "\n\n".join(joined)

    def block_at(offset: int) -> int:
        for start, end, idx in spans:
            if offset < end + 2:
                return idx
        return spans[-1][2]

    result = []
    for doc in splitter.create_documents([full]):
        piece = doc.page_content
        start = doc.metadata.get("start_index", 0)
        if start < 0:
            start = full.find(piece)
        end = max(start, start + len(piece) - 1)
        result.append(Chunk(
            index=start_index + len(result),
            content=_prefix(section.heading_path) + piece,
            heading_path=section.heading_path,
            source_type="PARAGRAPH",
            start_block=block_at(start),
            end_block=block_at(end),
            char_count=len(piece),
        ))
    return result


def _split_table(block: Block, heading_path: str, chunk_size: int, start_index: int) -> list[Chunk]:
    rows = [r for r in block.rows or [] if any(c.strip() for c in r)]
    if not rows:
        return []
    header, body = (rows[0], rows[1:]) if len(rows) > 1 else ([], rows)
    lines = []
    for row in body:
        if header:
            cells = [f"{h or f'列{i + 1}'}: {v}" for i, (h, v) in enumerate(zip(header, row)) if v.strip()]
        else:
            cells = [v for v in row if v.strip()]
        if cells:
            lines.append(" | ".join(cells))
    if not lines:  # 只有表头
        lines = [" | ".join(header)]

    groups, current, size = [], [], 0
    for line in lines:
        if current and size + len(line) > chunk_size:
            groups.append(current)
            current, size = [], 0
        current.append(line)
        size += len(line) + 1
    if current:
        groups.append(current)

    title = "表格（列：" + "、".join(h for h in header if h) + "）\n" if header else "表格\n"
    return [
        Chunk(
            index=start_index + i,
            content=_prefix(heading_path) + title + "\n".join(g),
            heading_path=heading_path,
            source_type="TABLE",
            start_block=block.idx,
            end_block=block.idx,
            char_count=sum(len(x) for x in g),
        )
        for i, g in enumerate(groups)
    ]
