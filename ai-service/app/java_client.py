"""Java 后端客户端：AI 工具通过它把工单真正落到 MySQL。

token 由 Java 透传进来，这里不解析、不校验，只原样带上，权限判定始终发生在 Java 侧。
"""
import logging
from typing import Any

import httpx

from app import config

logger = logging.getLogger(__name__)


class JavaApiError(Exception):
    """Java 接口调用失败，status 为 HTTP 状态码（网络异常时为 None）。"""

    def __init__(self, message: str, status: int | None = None) -> None:
        super().__init__(message)
        self.status = status


def _headers(token: str | None) -> dict[str, str]:
    return {"Authorization": token} if token else {}


async def _request(method: str, path: str, token: str | None, **kwargs: Any) -> Any:
    url = f"{config.JAVA_BASE_URL.rstrip('/')}{path}"
    try:
        async with httpx.AsyncClient(timeout=config.JAVA_TIMEOUT) as client:
            response = await client.request(method, url, headers=_headers(token), **kwargs)
    except httpx.HTTPError as exc:
        raise JavaApiError(f"Java 后端不可达：{exc}") from exc

    try:
        body = response.json()
    except ValueError as exc:
        raise JavaApiError(f"Java 返回非 JSON（HTTP {response.status_code}）", response.status_code) from exc

    if response.status_code >= 400 or body.get("code") != 0:
        raise JavaApiError(body.get("message") or f"HTTP {response.status_code}", response.status_code)
    return body.get("data")


async def create_ticket(
    token: str,
    *,
    title: str,
    content: str,
    category: str,
    priority: str,
    request_id: str | None = None,
) -> dict:
    """调用 POST /api/tickets 创建工单，返回 TicketVO。"""
    payload = {"title": title, "content": content, "category": category, "priority": priority}
    if request_id:
        payload["requestId"] = request_id
    data = await _request("POST", "/api/tickets", token, json=payload)
    if not isinstance(data, dict):
        raise JavaApiError("Java 建单返回数据格式异常")
    return data


async def get_ticket_by_no(token: str, ticket_no: str) -> dict | None:
    """调用 GET /api/tickets/by-no/{ticketNo} 精确查询。

    404（不存在）与 403（无权查看）统一返回 None：不向用户泄露他人工单是否存在。
    """
    try:
        data = await _request("GET", f"/api/tickets/by-no/{ticket_no}", token)
    except JavaApiError as exc:
        if exc.status in (403, 404):
            return None
        raise
    return data if isinstance(data, dict) else None


async def search_tickets(
    token: str,
    *,
    keyword: str | None = None,
    mine: bool = True,
    size: int = 5,
) -> list[dict]:
    """调用 GET /api/tickets 分页查询，返回工单列表。"""
    params: dict[str, Any] = {"page": 1, "size": size}
    if keyword:
        params["keyword"] = keyword
    if mine:
        params["mine"] = "true"
    data = await _request("GET", "/api/tickets", token, params=params)
    records = data.get("records") if isinstance(data, dict) else None
    return records if isinstance(records, list) else []
