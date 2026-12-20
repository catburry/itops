"""内存工单仓库：里程碑 3 让 AI 服务脱离 Java 也能独立演示工单工具。

里程碑 4 会把这两个工具的实现替换为调用 Java 后端接口，本模块仅作为降级/演示用途。
"""
import threading
from datetime import datetime

from pydantic import BaseModel

STATUS_LABELS = {
    "PENDING": "待处理",
    "IN_PROGRESS": "处理中",
    "RESOLVED": "已解决",
    "CLOSED": "已关闭",
}

CATEGORY_LABELS = {
    "NETWORK": "网络",
    "HARDWARE": "硬件",
    "SOFTWARE": "软件",
    "ACCOUNT": "账号",
    "OTHER": "其他",
}

PRIORITY_LABELS = {
    "LOW": "低",
    "MEDIUM": "中",
    "HIGH": "高",
    "URGENT": "紧急",
}


class TicketRecord(BaseModel):
    id: int
    ticket_no: str
    title: str
    description: str
    category: str
    priority: str
    status: str = "PENDING"
    creator_id: int | None = None
    creator_name: str = "匿名用户"
    created_at: datetime


class TicketStore:
    """进程内工单存储，使用锁保证并发安全。"""

    def __init__(self) -> None:
        self._lock = threading.RLock()
        self._tickets: list[TicketRecord] = []
        self._next_id = 1
        self._daily_seq: dict[str, int] = {}

    def create(
        self,
        *,
        title: str,
        description: str,
        category: str,
        priority: str,
        creator_id: int | None,
        creator_name: str,
    ) -> TicketRecord:
        """按 Java 后端同样的规则生成工单号：TK + yyyyMMdd + 4 位流水。"""
        with self._lock:
            today = datetime.now().strftime("%Y%m%d")
            seq = self._daily_seq.get(today, 0) + 1
            self._daily_seq[today] = seq
            record = TicketRecord(
                id=self._next_id,
                ticket_no=f"TK{today}{seq:04d}",
                title=title,
                description=description,
                category=category,
                priority=priority,
                creator_id=creator_id,
                creator_name=creator_name,
                created_at=datetime.now(),
            )
            self._next_id += 1
            self._tickets.append(record)
            return record

    def search(
        self,
        *,
        ticket_no: str | None = None,
        keyword: str | None = None,
        creator_id: int | None = None,
        limit: int = 5,
    ) -> list[TicketRecord]:
        """按工单号精确匹配，否则按关键词/创建人过滤，按创建时间倒序。"""
        with self._lock:
            items = list(self._tickets)
        if ticket_no:
            target = ticket_no.strip().upper()
            return [item for item in items if item.ticket_no.upper() == target]
        result = sorted(items, key=lambda item: item.created_at, reverse=True)
        if creator_id is not None:
            result = [item for item in result if item.creator_id == creator_id]
        if keyword:
            text = keyword.strip()
            result = [
                item
                for item in result
                if text in item.title or text in item.description or text in item.ticket_no
            ]
        return result[:limit]

    def list_all(self) -> list[TicketRecord]:
        with self._lock:
            return sorted(self._tickets, key=lambda item: item.created_at, reverse=True)


store = TicketStore()
