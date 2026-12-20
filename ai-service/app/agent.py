"""对话编排：意图识别 → 参数抽取 → 工具调用 → 回复生成，并返回可观测的执行轨迹。"""
import logging
import time
import uuid

from app import config
from app.intent import classify_intent
from app.kb_store import kb_store
from app.llm import ainvoke
from app.schemas import ChatRequest, ChatResponse, Source, Step, ToolCall
from app.tools import ToolContext, execute_tool, extract_create_args, extract_query_args

logger = logging.getLogger(__name__)

FAQ_PROMPT = """你是企业内部 IT 运维助手。请用简洁专业的中文回答员工的问题，给出可操作的步骤，最多 5 条。
当前知识库没有检索到相关内部资料，若你不确定具体答案，请如实说明，并建议员工补充故障现象以便创建工单。
员工问题：{message}"""

RAG_PROMPT = """你是企业内部 IT 运维助手。请严格依据下面的知识库片段回答员工问题，用简洁专业的中文给出可操作步骤，最多 5 条。
要求：
1. 只使用知识库中出现的流程、参数与结论，不要编造；
2. 知识库内容不足以回答时，直接说明，并建议员工补充现象后创建工单；
3. 不要把片段编号写进回答。

知识库片段：
{context}

员工问题：{message}"""

FAQ_FALLBACK = (
    "智能助手当前无法生成回答（本地模型不可用）。"
    "如果遇到设备或系统故障，请直接描述现象，我可以为你创建工单。"
)


def _elapsed_ms(start: float) -> int:
    return int((time.perf_counter() - start) * 1000)


def _create_reply(result: dict) -> str:
    if not result.get("success"):
        return f"创建工单失败：{result.get('error', '未知原因')}，请稍后重试或联系运维。"
    return (
        f"已为你创建工单 {result['ticket_no']}「{result['title']}」。\n"
        f"分类：{result['category_label']}，优先级：{result['priority_label']}，"
        f"当前状态：{result['status_label']}。\n"
        f"运维同学会尽快跟进，你可以随时问我“{result['ticket_no']} 处理到哪了”来查询进度。"
    )


def _query_reply(args: dict, result: dict) -> str:
    if not result.get("success"):
        return f"查询工单失败：{result.get('error', '未知原因')}，请稍后重试。"
    tickets = result.get("tickets") or []
    if not tickets:
        if args.get("ticket_no"):
            return f"没有查到工单 {args['ticket_no']}，请确认工单号是否正确；如果还没提交过，可以直接描述故障，我帮你创建。"
        return "没有查到匹配的工单。如果是新故障，直接描述现象，我可以帮你创建工单。"
    lines = [f"为你查到 {len(tickets)} 条工单："]
    for item in tickets:
        lines.append(
            f"• {item['ticket_no']}「{item['title']}」 状态：{item['status_label']}，"
            f"优先级：{item['priority_label']}，创建于 {item['created_at']}"
        )
    return "\n".join(lines)


async def _answer_question(message: str, sources: list[dict] | None = None) -> str:
    """基于知识库片段生成回答；模型不可用时直接回吐命中片段，保证 RAG 可用。"""
    sources = sources or []
    try:
        if sources:
            context = "\n\n".join(
                f"【{index}】{item['title']}\n{item['content']}"
                for index, item in enumerate(sources, start=1)
            )
            prompt = RAG_PROMPT.format(context=context, message=message)
        else:
            prompt = FAQ_PROMPT.format(message=message)
        answer = await ainvoke(prompt, max_tokens=config.REPLY_MAX_TOKENS)
        return answer.strip() or FAQ_FALLBACK
    except Exception as exc:
        logger.warning("知识问答生成失败：%r", exc)
        if sources:
            top = sources[0]
            return (
                f"本地模型暂时不可用，以下是从知识库「{top['title']}」中找到的处理建议：\n"
                f"{top['content'][:300]}"
            )
        return FAQ_FALLBACK


async def handle_chat(req: ChatRequest, token: str | None = None) -> ChatResponse:
    """一次对话的完整处理流程，所有外部依赖失败都降级而不是抛错。"""
    started = time.perf_counter()
    steps: list[Step] = []
    session_id = req.session_id or uuid.uuid4().hex
    ctx = ToolContext(
        user_id=req.user_id,
        user_name=(req.user_name or "").strip() or "匿名用户",
        role=(req.role or "EMPLOYEE").upper(),
        token=token,
        # 内容指纹作为幂等键：同一用户重复提交同一句建单指令时返回原工单
        request_id=uuid.uuid5(uuid.NAMESPACE_URL, f"{req.user_id}:{req.message}").hex,
    )

    # 1. 意图识别
    begin = time.perf_counter()
    intent = await classify_intent(req.message)
    steps.append(
        Step(
            step=1,
            name="意图识别",
            detail=(
                f"{intent.intent}（置信度 {intent.confidence:.2f}，来源 {intent.source}）"
                f"：{intent.reason}"
            ),
            elapsed_ms=_elapsed_ms(begin),
        )
    )

    tool_call: ToolCall | None = None
    reply = ""
    degraded = False
    sources: list[Source] = []
    kb_mode = "none"

    try:
        if intent.intent == "CREATE_TICKET":
            # 2. 抽取建单字段
            begin = time.perf_counter()
            args = await extract_create_args(req.message)
            steps.append(
                Step(
                    step=2,
                    name="参数抽取",
                    detail=(
                        f"标题={args['title']}；分类={args['category']}；"
                        f"优先级={args['priority']}"
                    ),
                    elapsed_ms=_elapsed_ms(begin),
                )
            )
            # 3. 调用工具
            begin = time.perf_counter()
            result = await execute_tool("create_ticket", args, ctx)
            degraded = degraded or bool(result.get("degraded"))
            tool_call = ToolCall(
                name="create_ticket",
                arguments=args,
                result=result,
                success=bool(result.get("success")),
                elapsed_ms=_elapsed_ms(begin),
            )
            steps.append(
                Step(
                    step=3,
                    name="调用工具 create_ticket",
                    detail=(
                        f"已创建工单 {result.get('ticket_no')}（数据源 {result.get('source')}）"
                        if result.get("success")
                        else f"失败：{result.get('error')}"
                    ),
                    elapsed_ms=tool_call.elapsed_ms,
                )
            )
            reply = _create_reply(result)

        elif intent.intent == "QUERY_TICKET":
            begin = time.perf_counter()
            args = await extract_query_args(req.message)
            steps.append(
                Step(
                    step=2,
                    name="参数抽取",
                    detail=(
                        f"工单号={args['ticket_no'] or '空'}；关键词={args['keyword'] or '空'}；"
                        f"范围={args['scope']}"
                    ),
                    elapsed_ms=_elapsed_ms(begin),
                )
            )
            begin = time.perf_counter()
            result = await execute_tool("query_ticket", args, ctx)
            degraded = degraded or bool(result.get("degraded"))
            tool_call = ToolCall(
                name="query_ticket",
                arguments=args,
                result=result,
                success=bool(result.get("success")),
                elapsed_ms=_elapsed_ms(begin),
            )
            steps.append(
                Step(
                    step=3,
                    name="调用工具 query_ticket",
                    detail=(
                        f"命中 {result.get('count', 0)} 条工单"
                        f"（数据源 {result.get('source')}）"
                    ),
                    elapsed_ms=tool_call.elapsed_ms,
                )
            )
            reply = _query_reply(args, result)

        else:
            # 知识问答 / 闲聊：知识问答先检索知识库，再把命中片段交给模型生成
            if intent.intent == "KNOWLEDGE_QA":
                begin = time.perf_counter()
                hits = await kb_store.aretrieve(req.message)
                kb_mode = kb_store.status().get("mode", "memory") if hits else "empty"
                sources = [
                    Source(
                        title=hit.get("title") or "未命名文档",
                        source=hit.get("source") or "",
                        category=hit.get("category") or "OTHER",
                        score=float(hit.get("score") or 0),
                        content=hit.get("content") or "",
                    )
                    for hit in hits
                ]
                steps.append(
                    Step(
                        step=2,
                        name="知识库检索",
                        detail=(
                            f"命中 {len(hits)} 条片段（{kb_mode} 检索）"
                            if hits
                            else "未命中相关知识，改用通用问答"
                        ),
                        elapsed_ms=_elapsed_ms(begin),
                    )
                )
            begin = time.perf_counter()
            reply = await _answer_question(
                req.message, [item.model_dump() for item in sources]
            )
            steps.append(
                Step(
                    step=len(steps) + 1,
                    name="生成回答",
                    detail=(
                        f"基于知识库 {len(sources)} 条引用生成回答"
                        if sources
                        else "未命中工单工具，走通用问答"
                    ),
                    elapsed_ms=_elapsed_ms(begin),
                )
            )
    except Exception as exc:  # 兜底，保证接口始终返回 200 与可读信息
        logger.exception("对话流程异常")
        reply = f"处理你的问题时出现异常：{exc}。请稍后重试，或直接联系运维同学。"

    steps.append(
        Step(
            step=len(steps) + 1,
            name="回复生成",
            detail=f"输出 {len(reply)} 字",
            elapsed_ms=0,
        )
    )

    return ChatResponse(
        session_id=session_id,
        reply=reply,
        intent=intent,
        tool_call=tool_call,
        steps=steps,
        elapsed_ms=_elapsed_ms(started),
        model=config.CHAT_MODEL,
        degraded=degraded,
        sources=sources,
        kb_mode=kb_mode,
    )
