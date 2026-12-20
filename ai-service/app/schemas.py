"""接口与内部数据结构定义。"""
from typing import Any, Literal

from pydantic import BaseModel, Field

IntentType = Literal["CREATE_TICKET", "QUERY_TICKET", "KNOWLEDGE_QA", "CHITCHAT"]

IntentSource = Literal["llm", "rule"]


class ChatRequest(BaseModel):
    """对话请求，里程碑 4 起由 Java 后端转发传入用户上下文。"""

    message: str = Field(min_length=1, max_length=1000, description="用户原始输入")
    session_id: str | None = Field(default=None, description="会话标识，缺省时由服务端生成")
    user_id: int | None = Field(default=None, description="当前用户 ID")
    user_name: str | None = Field(default=None, description="当前用户姓名")
    role: str | None = Field(default="EMPLOYEE", description="EMPLOYEE / AGENT / ADMIN")


class IntentRequest(BaseModel):
    message: str = Field(min_length=1, max_length=1000)


class IntentResult(BaseModel):
    intent: IntentType
    confidence: float = 0.6
    reason: str = ""
    source: IntentSource = "llm"


class Step(BaseModel):
    """agent 执行轨迹中的一步，便于前端展示"AI 思考过程"。"""

    step: int
    name: str
    detail: str
    elapsed_ms: int


class ToolCall(BaseModel):
    name: str
    arguments: dict[str, Any]
    result: dict[str, Any]
    success: bool
    elapsed_ms: int


class Source(BaseModel):
    """知识库引用片段，前端用于展示「引用来源」。"""

    title: str
    source: str = ""
    category: str = "OTHER"
    score: float = 0.0
    content: str = ""


class ChatResponse(BaseModel):
    session_id: str
    reply: str
    intent: IntentResult
    tool_call: ToolCall | None = None
    steps: list[Step] = Field(default_factory=list)
    elapsed_ms: int
    model: str
    degraded: bool = False
    sources: list[Source] = Field(default_factory=list)
    # milvus：向量检索；memory：内存降级检索；empty：已检索但无命中；none：未走知识库
    kb_mode: str = "none"
