from langchain_community.retrievers import BM25Retriever

from app.retrieval.bm25 import tokenize


def test_tokenize_drops_punctuation_and_lowercases():
    tokens = tokenize("Redis 的 AOF 持久化，是什么？")
    assert "redis" in tokens and "aof" in tokens and "持久" in tokens
    assert "，" not in tokens and "？" not in tokens and " " not in tokens
    assert "的" not in tokens and "什么" not in tokens


def test_tiny_corpus_term_overlap():
    texts = ["Redis 是基于内存的键值数据库", "RDB 是快照持久化，AOF 记录每条写命令"]
    bm25 = BM25Retriever.from_texts(texts, preprocess_func=tokenize).vectorizer
    q = tokenize("AOF 是什么")
    # 两个分块时 IDF 可能为 0，不能靠分数 > 0 判断，要看是否有共同词
    assert q == ["aof"]
    assert any(t in bm25.doc_freqs[1] for t in q)
    assert not any(t in bm25.doc_freqs[0] for t in q)
