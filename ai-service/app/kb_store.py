"""知识库存储：Milvus 向量库 + 进程内向量缓存双通道。

- 文档注册表持久化在 data/kb_documents.json，重建索引不会丢数据；
- Milvus 可用时走向量检索，不可用（或运行中掉线）时自动降级为内存余弦检索；
- 所有操作都保证不会把异常抛给调用方，由接口层决定返回降级信息。
"""
import asyncio
import hashlib
import json
import logging
import math
import threading
import uuid
from datetime import datetime
from pathlib import Path

from langchain_text_splitters import RecursiveCharacterTextSplitter

from app import config
from app.embedding import embed

logger = logging.getLogger(__name__)

DATA_DIR = Path(__file__).resolve().parent.parent / config.KB_DATA_DIR
SEED_DIR = DATA_DIR / "kb"
REGISTRY_FILE = DATA_DIR / "kb_documents.json"

DEFAULT_CATEGORY = "OTHER"
VALID_CATEGORIES = {"NETWORK", "HARDWARE", "SOFTWARE", "ACCOUNT", "OTHER"}

_splitter = RecursiveCharacterTextSplitter(
    chunk_size=config.KB_CHUNK_SIZE,
    chunk_overlap=config.KB_CHUNK_OVERLAP,
    separators=["\n\n", "\n", "。", "；", "，", " ", ""],
)


class KBError(Exception):
    """知识库不可用（例如向量模型不可达），由接口层转成 503。"""


def _now() -> str:
    return datetime.now().strftime("%Y-%m-%d %H:%M:%S")


def _cosine(left: list[float], right: list[float]) -> float:
    if not left or not right or len(left) != len(right):
        return 0.0
    dot = sum(a * b for a, b in zip(left, right))
    norm = math.sqrt(sum(a * a for a in left)) * math.sqrt(sum(b * b for b in right))
    return dot / norm if norm else 0.0


def _keyword_score(query: str, content: str) -> float:
    """中文没有空格分词，用字符二元组重合度做轻量关键词打分。"""
    text = query.strip()
    if len(text) < 2:
        return 0.0
    grams = {text[i : i + 2] for i in range(len(text) - 1)}
    if not grams:
        return 0.0
    hit = sum(1 for gram in grams if gram in content)
    return hit / len(grams)


def _normalize_category(value: str | None) -> str:
    candidate = (value or "").strip().upper()
    return candidate if candidate in VALID_CATEGORIES else DEFAULT_CATEGORY


class KBStore:
    def __init__(self) -> None:
        self._lock = threading.RLock()
        self._client = None
        self._ready = False
        self._error: str | None = None
        self._chunks: dict[str, dict] = {}
        self._docs: list[dict] = []
        self._initialized = False

    # ---------- 初始化与 Milvus 连接 ----------
    def initialize(self) -> None:
        """建目录、载入注册表、首次导入种子文档并补齐向量索引。"""
        with self._lock:
            if self._initialized:
                return
            self._initialized = True
            try:
                DATA_DIR.mkdir(parents=True, exist_ok=True)
                SEED_DIR.mkdir(parents=True, exist_ok=True)
                self._docs = self._load_registry()
                if not self._docs:
                    self._docs = self._load_seed_docs()
                    if self._docs:
                        self._save_registry()
                self._connect()
                self._index_missing()
            except Exception as exc:  # 初始化失败也要让服务起来，检索时再降级
                self._error = str(exc)
                logger.warning("知识库初始化未完成：%s", exc)

    def _connect(self) -> None:
        try:
            from pymilvus import DataType, MilvusClient

            client = MilvusClient(
                uri=f"http://{config.MILVUS_HOST}:{config.MILVUS_PORT}", timeout=8
            )
            if not client.has_collection(config.MILVUS_COLLECTION):
                schema = client.create_schema(auto_id=False, enable_dynamic_field=False)
                schema.add_field(
                    "chunk_id", DataType.VARCHAR, is_primary=True, max_length=64
                )
                schema.add_field("doc_id", DataType.VARCHAR, max_length=64)
                schema.add_field("title", DataType.VARCHAR, max_length=255)
                schema.add_field("source", DataType.VARCHAR, max_length=255)
                schema.add_field("category", DataType.VARCHAR, max_length=32)
                schema.add_field("content", DataType.VARCHAR, max_length=4096)
                schema.add_field(
                    "embedding", DataType.FLOAT_VECTOR, dim=config.EMBEDDING_DIM
                )
                index_params = client.prepare_index_params()
                index_params.add_index(
                    field_name="embedding",
                    index_type="IVF_FLAT",
                    metric_type="COSINE",
                    params={"nlist": 128},
                )
                client.create_collection(
                    config.MILVUS_COLLECTION, schema=schema, index_params=index_params
                )
                logger.info("已创建 Milvus 集合 %s", config.MILVUS_COLLECTION)
            self._client = client
            self._ready = True
            self._error = None
            logger.info("知识库已连接 Milvus %s:%s", config.MILVUS_HOST, config.MILVUS_PORT)
        except Exception as exc:
            self._client = None
            self._ready = False
            self._error = f"Milvus 不可用：{exc}"
            logger.warning("连接 Milvus 失败，知识库降级为内存检索：%s", exc)

    def _mark_down(self, exc: Exception) -> None:
        self._ready = False
        self._error = f"Milvus 运行中不可用：{exc}"
        logger.warning("Milvus 运行异常，切换内存检索：%s", exc)

    # ---------- 文档注册表 ----------
    def _load_registry(self) -> list[dict]:
        if not REGISTRY_FILE.exists():
            return []
        try:
            data = json.loads(REGISTRY_FILE.read_text(encoding="utf-8"))
            return data if isinstance(data, list) else []
        except (OSError, json.JSONDecodeError) as exc:
            logger.warning("读取知识库注册表失败：%s", exc)
            return []

    def _save_registry(self) -> None:
        try:
            REGISTRY_FILE.write_text(
                json.dumps(self._docs, ensure_ascii=False, indent=2), encoding="utf-8"
            )
        except OSError as exc:
            logger.warning("保存知识库注册表失败：%s", exc)

    def _load_seed_docs(self) -> list[dict]:
        """从 data/kb/*.md 读取内置知识，首行 # 标题，分类：XXX 单独一行。"""
        docs: list[dict] = []
        for path in sorted(SEED_DIR.glob("*.md")):
            try:
                text = path.read_text(encoding="utf-8")
            except OSError as exc:
                logger.warning("读取种子文档 %s 失败：%s", path.name, exc)
                continue
            lines = [line.rstrip() for line in text.splitlines()]
            title = next(
                (line[2:].strip() for line in lines if line.startswith("# ")),
                path.stem,
            )
            category = DEFAULT_CATEGORY
            body_lines: list[str] = []
            for line in lines:
                if line.startswith("# "):
                    continue
                if line.startswith("分类："):
                    category = _normalize_category(line.split("：", 1)[1])
                    continue
                body_lines.append(line)
            content = "\n".join(body_lines).strip()
            if not content:
                continue
            docs.append(
                {
                    "id": hashlib.md5(path.name.encode("utf-8")).hexdigest()[:12],
                    "title": title[:255],
                    "category": category,
                    "source": path.name,
                    "content": content,
                    "chunks": 0,
                    "created_at": _now(),
                }
            )
        return docs

    # ---------- 索引 ----------
    def _doc_chunks(self, doc: dict) -> list[dict]:
        pieces = _splitter.split_text(doc["content"])
        if not pieces:
            pieces = [doc["content"]]
        chunks: list[dict] = []
        for index, piece in enumerate(pieces):
            text = piece.strip()
            if not text:
                continue
            vector = embed(f"{doc['title']}\n{text}")
            chunks.append(
                {
                    "chunk_id": f"{doc['id']}#{index}",
                    "doc_id": doc["id"],
                    "title": doc["title"],
                    "source": doc["source"],
                    "category": doc["category"],
                    "content": text,
                    "embedding": vector,
                }
            )
        return chunks

    def _insert_milvus(self, chunk: dict) -> None:
        if not self._ready or self._client is None:
            return
        try:
            self._client.insert(
                config.MILVUS_COLLECTION,
                data=[{key: chunk[key] for key in chunk}],
            )
        except Exception as exc:
            self._mark_down(exc)

    def _index_doc(self, doc: dict) -> int:
        chunks = self._doc_chunks(doc)
        for chunk in chunks:
            self._chunks[chunk["chunk_id"]] = chunk
            self._insert_milvus(chunk)
        return len(chunks)

    def _index_missing(self) -> None:
        """从 Milvus 恢复内存缓存，并补齐尚未建索引的文档。"""
        existing: set[str] = set()
        counts: dict[str, int] = {}
        if self._ready and self._client is not None:
            try:
                rows = self._client.query(
                    config.MILVUS_COLLECTION,
                    filter='chunk_id != ""',
                    output_fields=[
                        "chunk_id",
                        "doc_id",
                        "title",
                        "source",
                        "category",
                        "content",
                        "embedding",
                    ],
                    limit=16384,
                )
                for row in rows:
                    chunk_id = row.get("chunk_id")
                    if not chunk_id:
                        continue
                    self._chunks[chunk_id] = {
                        "chunk_id": chunk_id,
                        "doc_id": row.get("doc_id"),
                        "title": row.get("title"),
                        "source": row.get("source"),
                        "category": row.get("category"),
                        "content": row.get("content", ""),
                        "embedding": row.get("embedding") or [],
                    }
                    existing.add(row.get("doc_id"))
                    counts[row.get("doc_id")] = counts.get(row.get("doc_id"), 0) + 1
            except Exception as exc:
                self._mark_down(exc)
        for doc in self._docs:
            if doc["id"] in existing:
                doc["chunks"] = counts.get(doc["id"], doc.get("chunks", 0))
                continue
            try:
                doc["chunks"] = self._index_doc(doc)
            except Exception as exc:
                logger.warning("文档 %s 建索引失败：%s", doc["title"], exc)
                doc["chunks"] = 0
                self._error = f"向量化失败：{exc}"
        self._save_registry()

    # ---------- 对外操作 ----------
    def status(self) -> dict:
        with self._lock:
            mode = "milvus" if self._ready else "memory"
            return {
                "mode": mode,
                "documents": len(self._docs),
                "chunks": len(self._chunks),
                "collection": config.MILVUS_COLLECTION,
                "embeddingModel": config.EMBEDDING_MODEL,
                "embeddingDim": config.EMBEDDING_DIM,
                "error": self._error,
            }

    def list_documents(self) -> list[dict]:
        with self._lock:
            return [
                {key: value for key, value in doc.items() if key != "content"}
                | {"excerpt": doc.get("content", "")[:80]}
                for doc in self._docs
            ]

    def add_document(
        self,
        *,
        title: str,
        content: str,
        category: str | None = None,
        source: str | None = None,
    ) -> dict:
        clean_title = (title or "").strip()
        clean_content = (content or "").strip()
        if not clean_title or not clean_content:
            raise ValueError("标题和内容不能为空")
        doc = {
            "id": uuid.uuid4().hex[:12],
            "title": clean_title[:255],
            "category": _normalize_category(category),
            "source": (source or "").strip()[:255] or "手工录入",
            "content": clean_content,
            "chunks": 0,
            "created_at": _now(),
        }
        with self._lock:
            try:
                doc["chunks"] = self._index_doc(doc)
            except Exception as exc:
                raise KBError(f"文档向量化失败：{exc}") from exc
            self._docs.append(doc)
            self._save_registry()
            return {key: value for key, value in doc.items() if key != "content"}

    def delete_document(self, doc_id: str) -> bool:
        with self._lock:
            target = next((doc for doc in self._docs if doc["id"] == doc_id), None)
            if target is None:
                return False
            if self._ready and self._client is not None:
                try:
                    self._client.delete(
                        config.MILVUS_COLLECTION, filter=f'doc_id == "{doc_id}"'
                    )
                except Exception as exc:
                    self._mark_down(exc)
            for chunk_id in [
                key for key, chunk in self._chunks.items() if chunk["doc_id"] == doc_id
            ]:
                self._chunks.pop(chunk_id, None)
            self._docs = [doc for doc in self._docs if doc["id"] != doc_id]
            self._save_registry()
            return True

    def reindex(self) -> dict:
        with self._lock:
            self._chunks.clear()
            # Milvus 重启后旧连接可能缓存过期节点，先重建客户端再清理集合
            self._client = None
            self._ready = False
            self._connect()
            if self._ready and self._client is not None:
                try:
                    self._client.drop_collection(config.MILVUS_COLLECTION)
                except Exception as exc:
                    logger.warning("删除旧集合失败，改为清空数据：%s", exc)
                    try:
                        self._client.delete(
                            config.MILVUS_COLLECTION, filter='chunk_id != ""'
                        )
                    except Exception as inner:
                        self._mark_down(inner)
                        raise KBError(f"清空旧索引失败：{inner}") from inner
                self._client = None
                self._ready = False
                self._connect()
            for doc in self._docs:
                try:
                    doc["chunks"] = self._index_doc(doc)
                except Exception as exc:
                    doc["chunks"] = 0
                    self._error = f"向量化失败：{exc}"
                    raise KBError(self._error) from exc
            self._save_registry()
            return self.status()

    def retrieve(self, query: str, top_k: int | None = None) -> list[dict]:
        """先向量检索，Milvus 不可用时用内存余弦检索；无命中返回空列表。"""
        text = (query or "").strip()
        if not text:
            return []
        limit = top_k or config.KB_TOP_K
        try:
            vector = embed(text)
        except Exception as exc:
            logger.warning("问题向量化失败，知识库跳过检索：%s", exc)
            return []

        with self._lock:
            if self._ready and self._client is not None:
                try:
                    results = self._client.search(
                        config.MILVUS_COLLECTION,
                        data=[vector],
                        anns_field="embedding",
                        limit=limit,
                        output_fields=[
                            "chunk_id",
                            "doc_id",
                            "title",
                            "source",
                            "category",
                            "content",
                        ],
                        search_params={
                            "metric_type": "COSINE",
                            "params": {"nprobe": 16},
                        },
                    )
                    hits = []
                    for item in (results[0] if results else []):
                        entity = item.get("entity") or {}
                        hits.append(
                            {
                                "id": item.get("id"),
                                "doc_id": entity.get("doc_id"),
                                "title": entity.get("title"),
                                "source": entity.get("source"),
                                "category": entity.get("category"),
                                "content": entity.get("content", ""),
                                "score": round(float(item.get("distance", 0)), 4),
                            }
                        )
                    hits = [hit for hit in hits if hit["score"] >= config.KB_MIN_SCORE]
                    if hits:
                        # 只保留与最佳命中接近的片段，避免带出明显无关的引用
                        best = hits[0]["score"]
                        return [hit for hit in hits if hit["score"] >= best - 0.1]
                except Exception as exc:
                    self._mark_down(exc)

            scored = []
            for chunk in self._chunks.values():
                cosine = _cosine(vector, chunk["embedding"])
                keyword = _keyword_score(text, chunk["content"])
                score = 0.75 * cosine + 0.25 * keyword
                if score >= config.KB_MIN_SCORE:
                    scored.append(
                        {
                            "id": chunk["chunk_id"],
                            "doc_id": chunk["doc_id"],
                            "title": chunk["title"],
                            "source": chunk["source"],
                            "category": chunk["category"],
                            "content": chunk["content"],
                            "score": round(score, 4),
                        }
                    )
            scored.sort(key=lambda item: item["score"], reverse=True)
            if not scored:
                return []
            best = scored[0]["score"]
            return [item for item in scored if item["score"] >= best - 0.1][:limit]

    # ---------- 异步封装：避免阻塞事件循环 ----------
    async def ainitialize(self) -> None:
        await asyncio.to_thread(self.initialize)

    async def astatus(self) -> dict:
        return await asyncio.to_thread(self.status)

    async def alist_documents(self) -> list[dict]:
        return await asyncio.to_thread(self.list_documents)

    async def aadd_document(self, **kwargs) -> dict:
        return await asyncio.to_thread(self.add_document, **kwargs)

    async def adelete_document(self, doc_id: str) -> bool:
        return await asyncio.to_thread(self.delete_document, doc_id)

    async def areindex(self) -> dict:
        return await asyncio.to_thread(self.reindex)

    async def aretrieve(self, query: str, top_k: int | None = None) -> list[dict]:
        return await asyncio.to_thread(self.retrieve, query, top_k)


kb_store = KBStore()
