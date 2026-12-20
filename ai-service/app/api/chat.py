"""对话相关接口。"""
from fastapi import APIRouter, Header

from app.agent import handle_chat
from app.intent import classify_intent
from app.schemas import ChatRequest, ChatResponse, IntentRequest, IntentResult

router = APIRouter(prefix="/api/v1", tags=["chat"])


@router.post("/chat", response_model=ChatResponse, summary="对话：意图识别 + 工具调用")
async def chat(req: ChatRequest, authorization: str | None = Header(default=None)) -> ChatResponse:
    return await handle_chat(req, authorization)


@router.post("/intent", response_model=IntentResult, summary="仅做意图识别")
async def intent(req: IntentRequest) -> IntentResult:
    return await classify_intent(req.message)
