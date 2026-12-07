# Citea · 溯语

> 有据可查的个人知识库问答助手 —— 基于检索增强生成（RAG），回答只依据你的私人笔记与文档，并支持引文级溯源、多供应商模型管理与深度思考过程展示。

## 核心特性

- **精准引文溯源**：支持 Markdown、Word（`.docx` / `.doc`）与纯文本入库，自动提取标题路径并语义切块；回答内附带可点击引用编号 `[n]`，联动右侧栏定位原始片段与相似度得分，低置信度自动拒答。
- **三种检索模式**：内置 `pgvector` 语义检索、`BM25` 关键词检索与直接问答对照模式，支持多轮追问改写。
- **可视化多模型中心**：在「设置 → 模型」中独立管理**对话模型**与**向量模型**，内置智谱 GLM、DeepSeek、阿里云百炼、Kimi、OpenAI、Gemini、Ollama 及自定义 OpenAI 兼容接口；支持单 API Key 自动拉取可用模型列表、向量维度自动探测，密钥经 **AES-256-GCM** 加密存储于数据库。
- **深度思考与推理强度**：根据模型能力自适应展示推理强度滑块（`不思考 / 低 / 中 / 高`），流式展示思考过程、自动折叠并记录耗时。
- **ChatGPT 风格对话体验**：支持原地「重新回答」与多版本切换（`< 1 / N >`，持久化选中状态）、跨知识库对话树与全局搜索、侧栏满高悬浮预览、浅色 / 深色 / 跟随系统主题无缝过渡。

## 系统架构

```text
Browser (Vue 3 + TypeScript + TDesign)
   │  HTTP / SSE (/api/*)
   ▼
Java BFF (Spring Boot 4 · Java 21 · MyBatis-Plus · Flyway)
   │  Internal HTTP / SSE (X-Internal-Token)
   ├──▶ Python AI Service (FastAPI · LangChain · pgvector · BM25)
   │         └──▶ OpenAI-Compatible LLM & Embedding APIs
   └──▶ PostgreSQL 17 + pgvector
```

- **前端（`frontend/`）**：Vue 3、Vite 8、Pinia、TDesign Vue Next，仅与 Java BFF 通信。
- **Java 工程层（`backend/`）**：Spring Boot 4.1、JDK 21、Spring Security JWT、Flyway 自动迁移、Apache POI / CommonMark 文档解析、SSE 流式转发与用户密钥加密。
- **Python AI 层（`ai-service/`）**：FastAPI、LangChain、`psycopg` + `pgvector`、`jieba` + `rank-bm25`，只向内网暴露，由共享令牌鉴权。

## 目录结构

```text
.
├── backend/              # Java 工程层（认证、知识库、文档解析、会话与模型管理）
├── ai-service/           # Python AI 服务（分块向量化、检索、追问改写与 RAG 流式生成）
├── frontend/             # Vue 3 前端应用
├── eval/                 # 离线评测问题集模板（eval/questions.jsonl）
├── docker-compose.yml    # PostgreSQL 17 + pgvector 容器编排
├── .env.example          # 统一环境变量模板
└── README.md
```

## 快速开始

### 前置依赖

- Docker & Docker Compose
- JDK 21
- Python 3.12 & [uv](https://docs.astral.sh/uv/)
- Node.js 20+（推荐与 `.nvmrc` 保持一致）

### 1. 配置环境变量

项目根目录下的一份 `.env` 由 Docker Compose、Java 后端、Python AI 服务和前端共同读取：

```bash
cp .env.example .env
```

编辑 `.env`，填写必填的安全密钥和数据库密码（其余参数已预填合理默认值）：

- `POSTGRES_PASSWORD`：PostgreSQL 密码
- `JWT_SECRET`：JWT 签名密钥（至少 32 位随机字符）
- `MODEL_SECRET`：数据库加密模型 API Key 所用密钥（至少 32 位随机字符）
- `INTERNAL_TOKEN`：Java 调用 Python AI 服务的内部共享令牌

可使用 `openssl rand -base64 32` 快速生成随机密钥。`.env` 已加入 `.gitignore`，不会被提交到仓库。

> 对话模型与向量模型的 API Key 无需写入 `.env`，首次登录系统后在界面内按账号加密配置即可。

### 2. 启动 PostgreSQL（pgvector）

```bash
docker compose up -d
```

> 若后续修改了 `.env` 中的 `POSTGRES_DB` / `POSTGRES_USER` / `POSTGRES_PASSWORD`，需重建数据卷（会清空库内数据）：`docker compose down -v && docker compose up -d`。

### 3. 启动 Java 后端

首次启动会自动通过 Flyway 完成表结构与 `vector` 扩展初始化：

```bash
cd backend
./mvnw spring-boot:run
```

> 若系统默认 JDK 不是 21，请先设置 `JAVA_HOME` 指向 JDK 21（例如 macOS Homebrew：`JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home ./mvnw spring-boot:run`）。

### 4. 启动 Python AI 服务

```bash
cd ai-service
uv sync
uv run python -m app
```

### 5. 启动前端

开发模式：

```bash
cd frontend
npm install
npm run dev
```

或生产构建预览（适合演示或通过内网穿透远程访问）：

```bash
cd frontend
npm install
npm run build && npm run preview
```

### 6. 首次使用

1. 浏览器打开 `http://localhost:<FRONTEND_PORT>`（`.env.example` 默认为 `5173`）并注册账号。
2. 点击左下角头像进入 **设置 → 模型**：
   - 在 **对话模型** 中选择供应商、粘贴 API Key、点击「获取模型」勾选要启用的模型并保存；
   - 在 **向量模型** 中添加并启用一个 Embedding 模型（支持自动探测向量维度）。
3. 创建知识库 → 上传笔记文档 → 开始有据可查的对话。

## 测试与构建

```bash
# Java 单元测试
cd backend && ./mvnw test

# Python 单元测试
cd ai-service && uv run pytest -q

# 前端类型检查与生产构建
cd frontend && npm run build
```

## 离线评测（可选）

`ai-service/eval/` 提供了检索与问答对比实验及压测脚本：

```bash
# 按 eval/questions.jsonl 格式准备问题集后运行对照实验
cd ai-service
uv run python -m eval.run_qa --kb-id <KB_ID> --set tune --modes vector,bm25,none
uv run python -m eval.report ../eval/runs/<RUN_DIR>

# 端到端并发性能测试（需同时运行 Java 后端与 Python AI 服务）
uv run python -m eval.perf --kb-id <KB_ID> --username <USER> --password <PASS> --n 100 --concurrency 1,3,5
```

## 常见问题

| 现象 | 原因与处理 |
| --- | --- |
| 启动提示 `.env` 缺少配置项 | 对照 `.env.example` 补齐对应变量并重启服务 |
| 文档入库失败提示「AI 服务不可用」 | 确认 Python AI 服务已启动且 `AI_SERVICE_PORT`、`INTERNAL_TOKEN` 与 `.env` 一致 |
| 提示知识库索引与当前向量模型不一致 | 更换向量模型后，在对应知识库的「文档管理」页点击「按当前模型重建全部索引」 |
| 模型连接失败或提示 API Key 无效 | 检查「设置 → 模型」中的 API Key、Base URL 与所选模型名称是否匹配 |
| Java 编译提示「不支持发行版本 21」 | 将 `JAVA_HOME` 指向 JDK 21 后重试 |
