"""大模型客户端封装：统一走 Ollama 的 OpenAI 兼容接口，提供 JSON 输出与解析能力。"""
import asyncio
import json
import re
from functools import lru_cache

from langchain_openai import ChatOpenAI

from app import config


@lru_cache(maxsize=2)
def _build_model(json_mode: bool) -> ChatOpenAI:
    """按是否 JSON 模式缓存客户端实例，避免每次请求重复建连。"""
    model_kwargs: dict = {}
    if json_mode:
        # Ollama 兼容接口会把该参数转换为 format=json，输出更稳定
        model_kwargs["response_format"] = {"type": "json_object"}
    return ChatOpenAI(
        model=config.CHAT_MODEL,
        base_url=config.OLLAMA_BASE_URL,
        api_key=config.OLLAMA_API_KEY,
        temperature=0,
        timeout=config.LLM_TIMEOUT,
        max_retries=1,
        model_kwargs=model_kwargs,
    )


async def ainvoke(prompt: str, *, json_mode: bool = False, max_tokens: int = 400) -> str:
    """调用模型并返回纯文本内容，超时或网络异常由调用方决定如何降级。"""
    model = _build_model(json_mode).bind(max_tokens=max_tokens)
    message = await asyncio.wait_for(model.ainvoke(prompt), timeout=config.LLM_TIMEOUT)
    content = message.content
    return content if isinstance(content, str) else str(content)


def parse_json(text: str) -> dict | None:
    """从模型输出中提取 JSON 对象，兼容 ```json 包裹与前后多余文字。"""
    cleaned = re.sub(r"```(?:json)?", "", text).replace("```", "").strip()
    start, end = cleaned.find("{"), cleaned.rfind("}")
    if start == -1 or end <= start:
        return None
    try:
        data = json.loads(cleaned[start : end + 1])
    except json.JSONDecodeError:
        return None
    return data if isinstance(data, dict) else None
