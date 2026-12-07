"""三种检索器共用的结构。都实现 LangChain 的 BaseRetriever，返回的 Document.metadata 字段一致，
问答流程的其余部分完全相同，对照实验只改变检索方式（技术方案 9.3 节）。"""
from langchain_core.documents import Document

# 只检索处理完成的文档
READY_FILTER = "c.kb_id = %s AND d.status = 'READY'"

CHUNK_COLUMNS = "c.id, c.doc_id, d.file_name, c.chunk_index, c.heading_path, c.content"


def to_document(row: dict, score: float) -> Document:
    return Document(
        page_content=row["content"],
        metadata={
            "chunk_id": row["id"],
            "doc_id": row["doc_id"],
            "doc_name": row["file_name"],
            "chunk_index": row["chunk_index"],
            "heading_path": row["heading_path"] or "",
            "score": round(float(score), 4),
        },
    )
