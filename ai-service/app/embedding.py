"""文本向量化：调用 Ollama 的 nomic-embed-text，失败时由调用方决定降级策略。"""
import logging

import httpx

from app import config

logger = logging.getLogger(__name__)


class EmbeddingError(Exception):
    """向量化失败（模型未拉取、Ollama 不可达等）。"""


def _embed_payload(text: str) -> dict:
    return {"model": config.EMBEDDING_MODEL, "prompt": text}


async def aembed(text: str) -> list[float]:
    """把单段文本转成 768 维向量。"""
    try:
        async with httpx.AsyncClient(timeout=config.LLM_TIMEOUT) as client:
            response = await client.post(config.OLLAMA_EMBED_URL, json=_embed_payload(text))
        response.raise_for_status()
        data = response.json()
    except httpx.HTTPError as exc:
        raise EmbeddingError(f"向量化请求失败：{exc}") from exc

    vector = data.get("embedding")
    if not isinstance(vector, list) or not vector:
        raise EmbeddingError("向量化返回为空，请确认已 ollama pull nomic-embed-text")
    return [float(value) for value in vector]


async def aembed_many(texts: list[str]) -> list[list[float]]:
    """批量向量化，保持与输入顺序一致。"""
    return [await aembed(text) for text in texts]


def embed(text: str) -> list[float]:
    """同步版本：供启动初始化、重建索引等在线程中执行的任务使用。"""
    try:
        response = httpx.post(
            config.OLLAMA_EMBED_URL, json=_embed_payload(text), timeout=config.LLM_TIMEOUT
        )
        response.raise_for_status()
        data = response.json()
    except httpx.HTTPError as exc:
        raise EmbeddingError(f"向量化请求失败：{exc}") from exc

    vector = data.get("embedding")
    if not isinstance(vector, list) or not vector:
        raise EmbeddingError("向量化返回为空，请确认已 ollama pull nomic-embed-text")
    return [float(value) for value in vector]
