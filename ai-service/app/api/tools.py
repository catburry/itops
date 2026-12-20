"""工具相关接口：查看工具清单、直接调用工具、查看内存工单（便于独立验收）。"""
from typing import Any

from fastapi import APIRouter, Header, HTTPException
from pydantic import BaseModel, Field

from app.memory_store import STATUS_LABELS, store
from app.tools import TOOL_HANDLERS, TOOL_SPECS, ToolContext, execute_tool

router = APIRouter(prefix="/api/v1", tags=["tools"])


class ToolCallRequest(BaseModel):
    arguments: dict[str, Any] = Field(default_factory=dict)
    user_id: int | None = None
    user_name: str | None = None
    role: str = "EMPLOYEE"


@router.get("/tools", summary="工具清单")
def list_tools() -> dict:
    return {"count": len(TOOL_SPECS), "tools": TOOL_SPECS}


@router.post("/tools/{name}", summary="直接调用指定工具（跳过意图识别）")
async def call_tool(
    name: str,
    req: ToolCallRequest,
    authorization: str | None = Header(default=None),
) -> dict:
    if name not in TOOL_HANDLERS:
        raise HTTPException(status_code=404, detail=f"未知工具：{name}")
    ctx = ToolContext(
        user_id=req.user_id,
        user_name=(req.user_name or "").strip() or "匿名用户",
        role=(req.role or "EMPLOYEE").upper(),
        token=authorization,
    )
    return await execute_tool(name, req.arguments, ctx)


@router.get("/tickets", summary="查看内存工单列表（里程碑 3 演示用）")
def list_tickets() -> dict:
    records = store.list_all()
    return {
        "count": len(records),
        "tickets": [
            {
                "ticket_no": item.ticket_no,
                "title": item.title,
                "category": item.category,
                "priority": item.priority,
                "status": item.status,
                "status_label": STATUS_LABELS.get(item.status, item.status),
                "creator_name": item.creator_name,
                "created_at": item.created_at.strftime("%Y-%m-%d %H:%M:%S"),
            }
            for item in records
        ],
    }
