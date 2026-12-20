"""两个工单工具：创建工单 create_ticket、查询工单 query_ticket。

参数抽取同样交给大模型完成（JSON 模式），失败时用启发式规则兜底。
"""
import logging
import re
from dataclasses import dataclass

from app import config, java_client
from app.java_client import JavaApiError
from app.llm import ainvoke, parse_json
from app.memory_store import (
    CATEGORY_LABELS,
    PRIORITY_LABELS,
    STATUS_LABELS,
    TicketRecord,
    store,
)

logger = logging.getLogger(__name__)

VALID_CATEGORIES = {"NETWORK", "HARDWARE", "SOFTWARE", "ACCOUNT", "OTHER"}
VALID_PRIORITIES = {"LOW", "MEDIUM", "HIGH", "URGENT"}

TOOL_SPECS = [
    {
        "name": "create_ticket",
        "description": "把用户的故障描述整理成工单并提交，返回工单号与受理信息。",
        "parameters": {
            "type": "object",
            "properties": {
                "title": {"type": "string", "description": "不超过 20 字的故障标题"},
                "description": {"type": "string", "description": "完整的问题描述"},
                "category": {"type": "string", "enum": sorted(VALID_CATEGORIES)},
                "priority": {"type": "string", "enum": sorted(VALID_PRIORITIES)},
            },
            "required": ["title", "category", "priority"],
        },
    },
    {
        "name": "query_ticket",
        "description": "按工单号或关键词查询工单状态、处理人和创建时间。",
        "parameters": {
            "type": "object",
            "properties": {
                "ticket_no": {"type": "string", "description": "工单号，形如 TK202611240001"},
                "keyword": {"type": "string", "description": "标题或故障关键词"},
                "scope": {"type": "string", "enum": ["MINE", "ALL"], "description": "查询范围"},
            },
        },
    },
]

CREATE_EXTRACT_PROMPT = """你是 IT 运维工单助手，请从用户描述中抽取工单字段，只输出 JSON：
{{"title":"不超过20字的故障标题","description":"保留关键信息的完整问题描述","category":"NETWORK|HARDWARE|SOFTWARE|ACCOUNT|OTHER","priority":"LOW|MEDIUM|HIGH|URGENT"}}

分类标准：网络、无线、断网、VPN → NETWORK；打印机、电脑、显示器、键盘、硬件损坏 → HARDWARE；系统、软件、安装、崩溃、蓝屏 → SOFTWARE；账号、密码、权限、登录 → ACCOUNT；以上都不符 → OTHER。
优先级标准：完全无法工作或影响多人 → URGENT；严重影响主要工作 → HIGH；有替代方案、影响有限 → MEDIUM；几乎不影响工作 → LOW。

用户描述：{message}"""

QUERY_EXTRACT_PROMPT = """你是 IT 运维工单助手，请从用户问题中抽取查询条件，只输出 JSON：
{{"ticket_no":"工单号，形如 TK202611240001，没有则为空字符串","keyword":"标题或故障关键词，没有则为空字符串","scope":"MINE 或 ALL"}}

规则：明确提到其他人的工单或"所有工单"时用 ALL，否则用 MINE。

用户问题：{message}"""

CATEGORY_KEYWORDS: list[tuple[str, tuple[str, ...]]] = [
    ("NETWORK", ("网络", "WiFi", "wifi", "无线", "断网", "上网", "VPN", "网线", "路由器")),
    ("ACCOUNT", ("账号", "账户", "密码", "登录", "权限", "邮箱", "域账号")),
    ("SOFTWARE", ("软件", "系统", "安装", "崩溃", "蓝屏", "Office", "office", "驱动", "更新")),
    ("HARDWARE", ("打印机", "电脑", "显示器", "键盘", "鼠标", "主机", "硬件", "屏幕", "电池", "充电")),
]

URGENT_KEYWORDS = ("紧急", "急", "无法工作", "全部", "所有人", "宕机", "瘫痪")
HIGH_KEYWORDS = ("严重影响", "做不了", "用不了", "开不了机", "坏了")
LOW_KEYWORDS = ("有点", "偶尔", "不着急", "不影响")


@dataclass
class ToolContext:
    user_id: int | None = None
    user_name: str = "匿名用户"
    role: str = "EMPLOYEE"
    # Java 透传的 Sa-Token，原样回传给 Java 接口；缺省时工具走内存仓库
    token: str | None = None
    # 建单幂等键：同一用户对同一指令重复提交时复用同一个工单
    request_id: str | None = None

    @property
    def is_staff(self) -> bool:
        return self.role.upper() in {"AGENT", "ADMIN"}


def _normalize_category(value: str | None, message: str) -> str:
    candidate = (value or "").strip().upper()
    if candidate in VALID_CATEGORIES:
        return candidate
    for category, keywords in CATEGORY_KEYWORDS:
        if any(keyword in message for keyword in keywords):
            return category
    return "OTHER"


def _normalize_priority(value: str | None, message: str) -> str:
    candidate = (value or "").strip().upper()
    if candidate in VALID_PRIORITIES:
        return candidate
    if any(keyword in message for keyword in URGENT_KEYWORDS):
        return "URGENT"
    if any(keyword in message for keyword in HIGH_KEYWORDS):
        return "HIGH"
    if any(keyword in message for keyword in LOW_KEYWORDS):
        return "LOW"
    return "MEDIUM"


def _fallback_title(message: str) -> str:
    """没有模型时用第一句话作为标题，去掉常见口语词并截断。"""
    first_sentence = re.split(r"[，。,.!！?？\n]", message.strip())[0]
    cleaned = re.sub(r"^(你好|您好|我想|麻烦|帮我|帮忙|我要|请)+", "", first_sentence).strip()
    return (cleaned or message.strip())[:20] or "未命名故障"


async def extract_create_args(message: str) -> dict:
    """抽取建单字段，任何异常都退回规则结果，保证工具可用。"""
    data: dict = {}
    try:
        content = await ainvoke(
            CREATE_EXTRACT_PROMPT.format(message=message),
            json_mode=True,
            max_tokens=config.EXTRACT_MAX_TOKENS,
        )
        data = parse_json(content) or {}
    except Exception as exc:
        logger.warning("建单参数抽取降级为规则：%r", exc)
    return {
        "title": str(data.get("title") or "").strip()[:20] or _fallback_title(message),
        "description": str(data.get("description") or "").strip() or message.strip(),
        "category": _normalize_category(data.get("category"), message),
        "priority": _normalize_priority(data.get("priority"), message),
    }


async def extract_query_args(message: str) -> dict:
    """抽取查询条件，工单号用正则兜底。"""
    data: dict = {}
    try:
        content = await ainvoke(
            QUERY_EXTRACT_PROMPT.format(message=message),
            json_mode=True,
            max_tokens=config.EXTRACT_MAX_TOKENS,
        )
        data = parse_json(content) or {}
    except Exception as exc:
        logger.warning("查询参数抽取降级为规则：%r", exc)
    ticket_no = str(data.get("ticket_no") or "").strip().upper()
    if not ticket_no:
        matched = re.search(r"TK\d{12}", message.upper())
        ticket_no = matched.group(0) if matched else ""
    return {
        "ticket_no": ticket_no,
        "keyword": str(data.get("keyword") or "").strip()[:30],
        "scope": "ALL" if str(data.get("scope") or "").strip().upper() == "ALL" else "MINE",
    }


def _ticket_brief(record: TicketRecord) -> dict:
    return {
        "id": record.id,
        "ticket_no": record.ticket_no,
        "title": record.title,
        "category": record.category,
        "category_label": CATEGORY_LABELS.get(record.category, record.category),
        "priority": record.priority,
        "priority_label": PRIORITY_LABELS.get(record.priority, record.priority),
        "status": record.status,
        "status_label": STATUS_LABELS.get(record.status, record.status),
        "creator_name": record.creator_name,
        "created_at": record.created_at.strftime("%Y-%m-%d %H:%M:%S"),
    }


def _brief_from_java(vo: dict) -> dict:
    """把 Java TicketVO（驼峰 + 时间字符串）转成与内存记录一致的展示结构。"""
    category = vo.get("category")
    priority = vo.get("priority")
    status = vo.get("status")
    return {
        "id": vo.get("id"),
        "ticket_no": vo.get("ticketNo"),
        "title": vo.get("title"),
        "category": category,
        "category_label": CATEGORY_LABELS.get(category, category),
        "priority": priority,
        "priority_label": PRIORITY_LABELS.get(priority, priority),
        "status": status,
        "status_label": STATUS_LABELS.get(status, status),
        "creator_name": vo.get("creatorName"),
        "assignee_name": vo.get("assigneeName"),
        "created_at": vo.get("createTime"),
    }


def _resolve_create_args(args: dict) -> dict:
    message = str(args.get("description") or "")
    return {
        "title": str(args.get("title") or "").strip()[:20] or "未命名故障",
        "description": message,
        "category": _normalize_category(args.get("category"), message),
        "priority": _normalize_priority(args.get("priority"), message),
    }


def _create_in_memory(fields: dict, ctx: ToolContext) -> dict:
    record = store.create(
        title=fields["title"],
        description=fields["description"],
        category=fields["category"],
        priority=fields["priority"],
        creator_id=ctx.user_id,
        creator_name=ctx.user_name or "匿名用户",
    )
    return {"success": True, "source": "memory", **_ticket_brief(record)}


async def create_ticket(args: dict, ctx: ToolContext) -> dict:
    """创建工单：已登录用户经 Java 落 MySQL，失败或匿名时降级到内存仓库。"""
    fields = _resolve_create_args(args)
    if not ctx.token:
        return _create_in_memory(fields, ctx)
    try:
        vo = await java_client.create_ticket(
            ctx.token,
            title=fields["title"],
            content=fields["description"],
            category=fields["category"],
            priority=fields["priority"],
            request_id=ctx.request_id,
        )
        return {"success": True, "source": "java", **_brief_from_java(vo)}
    except JavaApiError as exc:
        # 建单是写操作，回调 Java 失败时必须如实告知未落库，不能降级到内存后伪造成功
        logger.warning("建单回调 Java 失败，本次不创建工单：%s", exc)
        return {
            "success": False,
            "degraded": True,
            "error": "工单系统暂时不可用（AI 服务无法连接后端）",
        }


def _resolve_query_args(args: dict, ctx: ToolContext) -> dict:
    ticket_no = str(args.get("ticket_no") or "").strip().upper() or None
    keyword = str(args.get("keyword") or "").strip() or None
    scope = "ALL" if ctx.is_staff and str(args.get("scope") or "").upper() == "ALL" else "MINE"
    return {"ticket_no": ticket_no, "keyword": keyword, "scope": scope}


def _query_in_memory(cond: dict, ctx: ToolContext) -> dict:
    creator_id = None if cond["scope"] == "ALL" else ctx.user_id
    records = store.search(ticket_no=cond["ticket_no"], keyword=cond["keyword"], creator_id=creator_id)
    return {
        "success": True,
        "source": "memory",
        "scope": cond["scope"],
        "count": len(records),
        "tickets": [_ticket_brief(record) for record in records],
    }


async def query_ticket(args: dict, ctx: ToolContext) -> dict:
    """查询工单：已登录用户经 Java（天然带权限），失败或匿名时查内存仓库。"""
    cond = _resolve_query_args(args, ctx)
    if not ctx.token:
        return _query_in_memory(cond, ctx)
    try:
        if cond["ticket_no"]:
            vo = await java_client.get_ticket_by_no(ctx.token, cond["ticket_no"])
            tickets = [_brief_from_java(vo)] if vo else []
        else:
            records = await java_client.search_tickets(
                ctx.token, keyword=cond["keyword"], mine=cond["scope"] == "MINE"
            )
            tickets = [_brief_from_java(item) for item in records]
        return {
            "success": True,
            "source": "java",
            "scope": cond["scope"],
            "count": len(tickets),
            "tickets": tickets,
        }
    except JavaApiError as exc:
        logger.warning("查询回调 Java 失败，降级到内存仓库：%s", exc)
        result = _query_in_memory(cond, ctx)
        result.update(degraded=True)
        return result


TOOL_HANDLERS = {"create_ticket": create_ticket, "query_ticket": query_ticket}


async def execute_tool(name: str, args: dict, ctx: ToolContext) -> dict:
    handler = TOOL_HANDLERS.get(name)
    if handler is None:
        return {"success": False, "error": f"未知工具：{name}"}
    try:
        return await handler(args, ctx)
    except Exception as exc:  # 工具内部异常不向上冒泡，交给 agent 组织回复
        logger.exception("工具执行失败：%s", name)
        return {"success": False, "error": str(exc)}
