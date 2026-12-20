"""配置项，统一从环境变量读取，未设置时使用本地开发默认值。"""
import os

# Ollama 提供的 OpenAI 兼容接口
OLLAMA_BASE_URL = os.getenv("OLLAMA_BASE_URL", "http://127.0.0.1:11434/v1")
OLLAMA_API_KEY = os.getenv("OLLAMA_API_KEY", "ollama")
CHAT_MODEL = os.getenv("CHAT_MODEL", "qwen2.5:3b")
EMBEDDING_MODEL = os.getenv("EMBEDDING_MODEL", "nomic-embed-text")
# Ollama 原生向量接口（OpenAI 兼容层 /v1/embeddings 不支持该模型）
OLLAMA_EMBED_URL = os.getenv("OLLAMA_EMBED_URL", "http://127.0.0.1:11434/api/embeddings")

# 大模型调用参数
LLM_TIMEOUT = float(os.getenv("LLM_TIMEOUT", "120"))
INTENT_MAX_TOKENS = int(os.getenv("INTENT_MAX_TOKENS", "200"))
EXTRACT_MAX_TOKENS = int(os.getenv("EXTRACT_MAX_TOKENS", "400"))
REPLY_MAX_TOKENS = int(os.getenv("REPLY_MAX_TOKENS", "500"))

# Milvus
MILVUS_HOST = os.getenv("MILVUS_HOST", "127.0.0.1")
MILVUS_PORT = int(os.getenv("MILVUS_PORT", "19530"))
MILVUS_COLLECTION = os.getenv("MILVUS_COLLECTION", "itops_kb")
# nomic-embed-text 的向量维度
EMBEDDING_DIM = int(os.getenv("EMBEDDING_DIM", "768"))

# 知识库 RAG 参数
KB_TOP_K = int(os.getenv("KB_TOP_K", "3"))
KB_MIN_SCORE = float(os.getenv("KB_MIN_SCORE", "0.5"))
KB_CHUNK_SIZE = int(os.getenv("KB_CHUNK_SIZE", "400"))
KB_CHUNK_OVERLAP = int(os.getenv("KB_CHUNK_OVERLAP", "60"))
# 文档注册表与种子文档所在目录（相对 ai-service 根目录）
KB_DATA_DIR = os.getenv("KB_DATA_DIR", "data")

# 里程碑 4 起，工具通过该地址回调 Java 后端；不可达时降级为内存工单仓库
JAVA_BASE_URL = os.getenv("JAVA_BASE_URL", "http://127.0.0.1:8080")
JAVA_TIMEOUT = float(os.getenv("JAVA_TIMEOUT", "5"))

# 服务端口
PORT = int(os.getenv("PORT", "8000"))
