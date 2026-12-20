"""AI 服务入口：健康检查、意图识别、工单工具、知识库 RAG 与对话编排。

里程碑 4 起工具优先回调 Java 接口落 MySQL，Java 不可达时降级为进程内仓库。
里程碑 5 起知识问答先检索 Milvus 知识库，Milvus 不可用时降级为内存向量检索。
"""
import logging
import socket
from contextlib import asynccontextmanager
from urllib.parse import urlparse

from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware

from app import config
from app.api import chat as chat_api
from app.api import kb as kb_api
from app.api import tools as tools_api
from app.kb_store import kb_store
from app.tools import TOOL_SPECS

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s - %(message)s")


@asynccontextmanager
async def lifespan(_: FastAPI):
    """启动时初始化知识库：建集合、导入种子文档、补齐向量索引。"""
    await kb_store.ainitialize()
    yield


app = FastAPI(title="ITOps AI Service", version="0.4.0", lifespan=lifespan)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["http://localhost:5173", "http://127.0.0.1:5173"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

app.include_router(chat_api.router)
app.include_router(tools_api.router)
app.include_router(kb_api.router)


def _port_open(host: str, port: int, timeout: float = 1.5) -> bool:
    """通过 TCP 连接判断依赖服务是否可达。"""
    try:
        with socket.create_connection((host, port), timeout=timeout):
            return True
    except OSError:
        return False


def _java_reachable() -> bool:
    parsed = urlparse(config.JAVA_BASE_URL)
    return _port_open(parsed.hostname or "127.0.0.1", parsed.port or 8080)


@app.get("/")
def index():
    return {"service": "ai-service", "version": "0.4.0", "docs": "/docs"}


@app.get("/api/v1/health")
def health():
    ollama_up = _port_open("127.0.0.1", 11434)
    milvus_up = _port_open(config.MILVUS_HOST, config.MILVUS_PORT)
    return {
        "service": "ai-service",
        "version": "0.4.0",
        "chatModel": config.CHAT_MODEL,
        "embeddingModel": config.EMBEDDING_MODEL,
        "ollama": "UP" if ollama_up else "DOWN",
        "milvus": "UP" if milvus_up else "DOWN",
        "java": "UP" if _java_reachable() else "DOWN",
        "kb": kb_store.status(),
        "tools": [spec["name"] for spec in TOOL_SPECS],
    }
