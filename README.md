# ITOps 工单智能 Agent

[![backend-ci](https://github.com/catburry/itops/actions/workflows/backend-ci.yml/badge.svg)](https://github.com/catburry/itops/actions/workflows/backend-ci.yml)
[![Java](https://img.shields.io/badge/Java-21-007396)](https://www.oracle.com/java/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.3.5-6DB33F)](https://spring.io/projects/spring-boot)
[![Vue](https://img.shields.io/badge/Vue-3-42B883)](https://vuejs.org/)
[![FastAPI](https://img.shields.io/badge/FastAPI-0.115-009688)](https://fastapi.tiangolo.com/)

IT 运维工单系统。Java 后端负责工单、用户与权限，Python 服务接本地大模型做意图识别、信息抽取与知识库问答，Vue 3 前端提供操作界面。

```
Vue 3（frontend，5173）
   │  HTTP，/api 由 Vite 代理
   ▼
Spring Boot（backend，8080；管理端口 8081）
   ├─ MySQL 8        itops_agent
   ├─ Redis          缓存 / 会话
   └─ AI Service（ai-service，8000，FastAPI）
        ├─ Ollama 11434    qwen2.5:3b（对话）、nomic-embed-text（向量）
        └─ Milvus 19530    collection: itops_kb
```

## 界面

| 运维概览 | 工单列表 |
| :---: | :---: |
| ![运维概览：工单量、状态分布、7 天新增、分类与优先级分布、AI 与知识库状态](docs/screenshots/01-dashboard.jpg) | ![工单列表：按状态与分类筛选](docs/screenshots/02-ticket-list.jpg) |
| **工单详情** | **AI 运维助手** |
| ![工单详情：状态流转、分配处理人、沟通记录](docs/screenshots/03-ticket-detail.jpg) | ![AI 助手：意图识别后检索知识库，引用 1 条来源并展示执行轨迹](docs/screenshots/04-ai-assistant.jpg) |

## 目录

| 目录 | 内容 |
| --- | --- |
| `backend/` | `itops-backend`，Spring Boot 3.3.5 + MyBatis-Plus 3.5.9 + Sa-Token 1.39，Java 21 |
| `frontend/` | Vue 3 + Vite 前端，开发端口 5173，`/api` 代理到 `127.0.0.1:8080` |
| `ai-service/` | FastAPI 服务：`intent` 意图识别、`agent` 抽取与回复、`kb_store`/`embedding` 知识库 RAG、`java_client` 回调后端 |
| `sql/` | `schema.sql`，建库建表 |
| `deploy/` | Milvus 依赖编排（etcd + minio + milvus standalone） |
| `specs/` | 需求与任务拆解（`m4-ai-integration/spec.md`、`tasks.md`） |
| `docs/` | 日志表容量与分区设计、面试问答整理 |
| `tools/` | Maven 配置、一键启动脚本、WSL/Docker 安装脚本 |
| `.github/` | `backend-ci.yml`：`backend/**` 有改动时跑 `mvn test` |

## 启动

```bash
# 1. 向量库依赖（etcd + minio + milvus，数据落在 deploy/volumes）
docker compose -f deploy/docker-compose.yml up -d

# 2. 本地模型
ollama pull qwen2.5:3b
ollama pull nomic-embed-text

# 3. 建表（MySQL 与 Redis 需本地已有）
mysql -uroot -p < sql/schema.sql

# 4. 后端
cd backend && mvn spring-boot:run          # 8080 / 管理端口 8081

# 5. AI 服务
cd ai-service
python -m venv .venv && .venv/Scripts/pip install -r requirements.txt
.venv/Scripts/python -m uvicorn app.main:app --port 8000

# 6. 前端
cd frontend && npm install && npm run dev  # http://127.0.0.1:5173
```

`tools/start-all.ps1` 是上面第 4~6 步的 PowerShell 版本。

## 配置

所有外部依赖都走「环境变量优先 + 本地默认值」的写法，方便本地直接跑、部署时只改环境变量：

| 配置 | 位置 | 默认值 |
| --- | --- | --- |
| `DB_HOST / DB_PORT / DB_NAME / DB_USERNAME / DB_PASSWORD` | `backend/src/main/resources/application.yml` | `127.0.0.1 / 3306 / itops_agent / root / 123456` |
| `JWT_SECRET` | 同上 | 开发用默认值，生产必须覆盖 |
| `OLLAMA_BASE_URL / CHAT_MODEL / EMBEDDING_MODEL` | `ai-service/app/config.py` | `127.0.0.1:11434/v1 / qwen2.5:3b / nomic-embed-text` |
| `MILVUS_HOST / MILVUS_PORT / MILVUS_COLLECTION` | 同上 | `127.0.0.1 / 19530 / itops_kb` |
| `JAVA_BASE_URL` | 同上 | `http://127.0.0.1:8080`，不可达时 AI 服务降级为内存工单仓库 |

生产环境配置见 `backend/src/main/resources/application-prod.yml`，其中密码与 JWT 密钥不设默认值，缺失即启动失败。

## 实测

本机 Windows 环境（MySQL 8 + Memurai + Ollama `qwen2.5:3b` + Milvus 2.5.4 容器）：

| 场景 | 结果 |
| --- | --- |
| AI 问答「连不上公司WiFi怎么办」 | 意图 `KNOWLEDGE_QA`、置信度 1.0、`kb_mode=milvus`、命中 1 条引用，端到端 11.3 秒 |
| 知识库状态 | 8 篇文档 / 8 个分块，`/api/ai/status` 返回 `kb.mode=milvus` |
| 演示数据 | 3 个账号（admin / agent / employee，密码均 `123456`）、11 条工单 |
| 后端流水线 | GitHub Actions `mvn test` 通过，28 秒 |

## 文档

- [日志表容量与分区设计](docs/日志表容量与分区设计.md)
- [AI 集成需求与任务拆解](specs/m4-ai-integration/spec.md)
