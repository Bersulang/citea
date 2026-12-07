"""PostgreSQL 连接池。表结构由 Java 端 Flyway 管理，本服务只写 doc_chunk，只读其他表。"""
import logging

from pgvector.psycopg import register_vector_async
from psycopg import AsyncConnection
from psycopg.rows import dict_row
from psycopg_pool import AsyncConnectionPool

from app.config import get_settings

log = logging.getLogger(__name__)

_pool: AsyncConnectionPool | None = None


async def _configure(conn: AsyncConnection) -> None:
    try:
        await register_vector_async(conn)
    except Exception:  # vector 扩展由 Java 首次启动时创建
        log.warning("数据库中还没有 vector 扩展，请先启动一次 Java 后端完成建表")
        raise
    conn.row_factory = dict_row


async def open_pool() -> None:
    global _pool
    _pool = AsyncConnectionPool(get_settings().conninfo, min_size=1, max_size=10,
                                configure=_configure, open=False)
    await _pool.open()


async def close_pool() -> None:
    if _pool is not None:
        await _pool.close()


def pool() -> AsyncConnectionPool:
    assert _pool is not None, "连接池未初始化"
    return _pool
