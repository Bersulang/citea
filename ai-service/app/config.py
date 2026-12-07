"""配置：全部从项目根目录的 .env 读取，代码中不设默认值。缺少任何一项都会在启动时报出变量名。

字段名与 .env 中的变量名一一对应（不区分大小写），含义见 .env.example。
"""
from functools import lru_cache
from pathlib import Path

from pydantic import ValidationError
from pydantic_settings import BaseSettings, SettingsConfigDict

ROOT = Path(__file__).resolve().parents[2]


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=ROOT / ".env", extra="ignore")

    # 对话模型运行参数（具体模型与密钥由用户界面保存并随请求传入；保留可选兜底以兼容离线评测脚本）
    llm_base_url: str = ""
    llm_api_key: str = ""
    llm_model: str = ""
    llm_temperature: float = 0.3
    llm_max_tokens: int = 2048
    llm_timeout_seconds: float = 60.0
    llm_max_retries: int = 2
    llm_extra_body: dict = {}

    # 嵌入模型运行参数（具体模型与密钥由用户界面保存并随请求传入）
    embedding_base_url: str = ""
    embedding_api_key: str = ""
    embedding_model: str = ""
    embedding_dim: int = 1024
    embedding_batch_size: int = 10
    embedding_max_retries: int = 2

    # 分块与检索
    chunk_size: int
    chunk_overlap: int
    retrieval_top_k: int
    score_threshold: float
    rewrite_history_turns: int
    answer_history_turns: int
    sse_ping_seconds: int

    # 服务与数据库
    ai_service_host: str
    ai_service_port: int
    backend_host: str
    backend_port: int
    internal_token: str
    postgres_host: str
    postgres_port: int
    postgres_db: str
    postgres_user: str
    postgres_password: str

    @property
    def conninfo(self) -> str:
        return (
            f"host={self.postgres_host} port={self.postgres_port} dbname={self.postgres_db} "
            f"user={self.postgres_user} password={self.postgres_password}"
        )


@lru_cache
def get_settings() -> Settings:
    try:
        return Settings()
    except ValidationError as e:
        problems = []
        for err in e.errors():
            name = str(err["loc"][0]).upper()
            problems.append(f"{name}（缺少）" if err["type"] == "missing" else f"{name}（{err['msg']}）")
        raise SystemExit(f"项目根目录 .env 配置有误：{'、'.join(problems)}。请参照 .env.example 补全。") from None
