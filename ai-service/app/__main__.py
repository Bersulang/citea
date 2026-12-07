"""启动 AI 服务：uv run python -m app（监听地址和端口来自 .env 的 AI_SERVICE_HOST / AI_SERVICE_PORT）。"""
import uvicorn

from app.config import get_settings

if __name__ == "__main__":
    s = get_settings()
    uvicorn.run("app.main:app", host=s.ai_service_host, port=s.ai_service_port)
