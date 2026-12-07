from app.ingest.splitter import Block, split_blocks
from app.rag.citation import parse_citations


def blocks():
    return [
        Block(idx=0, type="HEADING", level=1, text="第一章 Redis"),
        Block(idx=1, type="PARAGRAPH", text="Redis 是一个基于内存的键值数据库。" * 3),
        Block(idx=2, type="HEADING", level=2, text="1.1 持久化"),
        Block(idx=3, type="PARAGRAPH", text="RDB 是快照持久化。" * 40),
        Block(idx=4, type="PARAGRAPH", text="AOF 记录每条写命令。" * 40),
        Block(idx=5, type="TABLE", rows=[["方式", "优点"], ["RDB", "恢复快"], ["AOF", "丢数据少"]]),
        Block(idx=6, type="HEADING", level=1, text="第二章 MySQL"),
        Block(idx=7, type="PARAGRAPH", text="InnoDB 支持事务。"),
    ]


def test_sections_do_not_cross_headings():
    chunks = split_blocks(blocks(), chunk_size=200, chunk_overlap=30)
    paths = [c.heading_path for c in chunks]
    assert paths[0] == "第一章 Redis"
    assert "第一章 Redis > 1.1 持久化" in paths
    assert paths[-1] == "第二章 MySQL"
    assert all(c.content.startswith(f"【{c.heading_path}】") for c in chunks)
    assert [c.index for c in chunks] == list(range(len(chunks)))


def test_long_section_split_with_block_mapping():
    chunks = [c for c in split_blocks(blocks(), 200, 30)
              if c.heading_path.endswith("1.1 持久化") and c.source_type == "PARAGRAPH"]
    assert len(chunks) > 2
    assert all(c.char_count <= 200 for c in chunks)
    assert chunks[0].start_block == 3 and chunks[-1].end_block == 4
    # 按中文句号切分，不会截断在句子中间
    assert all(c.content.rstrip().endswith("。") for c in chunks)


def test_table_rows_carry_header():
    table = [c for c in split_blocks(blocks(), 200, 30) if c.source_type == "TABLE"]
    assert len(table) == 1
    assert "方式: RDB | 优点: 恢复快" in table[0].content
    assert table[0].start_block == table[0].end_block == 5


def test_citations():
    assert parse_citations("结论 [1]，另见 [3][2]，再次 [1]", 3) == [1, 3, 2]
    assert parse_citations("见 [1, 2] 和 [1、4]", 3) == [1, 2]
    assert parse_citations("没有引用", 3) == []
