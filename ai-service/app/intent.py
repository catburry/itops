"""意图识别：优先使用大模型 JSON 分类，失败时退回关键词规则，保证服务可用。"""
import logging

from app import config
from app.llm import ainvoke, parse_json
from app.schemas import IntentResult, IntentType

logger = logging.getLogger(__name__)

VALID_INTENTS: set[str] = {"CREATE_TICKET", "QUERY_TICKET", "KNOWLEDGE_QA", "CHITCHAT"}

INTENT_PROMPT = """你是企业内部 IT 运维助手的意图分类器。请把用户输入归类为以下四类之一：
CREATE_TICKET：用户明确要求报修、建单、提交工单、派人处理，需要人工跟进，例如"帮我建个单""帮我报修"。
QUERY_TICKET：查询自己提交的工单处理进度、状态或结果。
KNOWLEDGE_QA：咨询操作方法、排障步骤、申请流程、软件使用，包括"X 连不上怎么办""Y 怎么处理"这类求助排障问题。
CHITCHAT：寒暄、闲聊或与 IT 运维无关的内容。

判定优先级：用户问"怎么办 / 怎么处理 / 如何解决"时优先归为 KNOWLEDGE_QA，由助手先给处理建议；
只有明确说"建单 / 报修 / 提交工单 / 派人修"才归为 CREATE_TICKET。

只输出 JSON，不要解释，格式：
{{"intent":"四类之一","confidence":0到1之间的小数,"reason":"不超过20字的中文理由"}}

用户输入：{message}"""

# 规则兜底：先匹配明确的动作意图，再匹配求助排障，最后才把纯故障描述当成建单
RULE_KEYWORDS: list[tuple[IntentType, tuple[str, ...]]] = [
    ("QUERY_TICKET", ("工单号", "进度", "状态", "处理到哪", "处理得怎么样", "什么时候能好", "TK2", "我的工单")),
    ("CREATE_TICKET", ("建单", "创建工单", "提交工单", "报修", "报障", "派人", "人工处理", "帮我处理", "帮忙处理")),
    ("KNOWLEDGE_QA", ("怎么办", "怎么处理", "怎么解决", "如何", "怎么", "方法", "步骤", "流程", "申请", "设置", "配置", "教程", "是什么")),
]

# 只描述故障、没有明确诉求时，默认走建单，符合"报障即受理"的运维习惯
FAULT_KEYWORDS = ("坏了", "连不上", "打不开", "无法", "不能", "故障", "蓝屏", "断网", "没反应", "卡死")


def _rule_classify(message: str) -> IntentResult:
    """大模型不可用或输出异常时的确定性兜底。"""
    text = message.strip()
    for intent, keywords in RULE_KEYWORDS:
        if any(keyword in text for keyword in keywords):
            return IntentResult(intent=intent, confidence=0.55, reason="关键词兜底匹配", source="rule")
    if any(keyword in text for keyword in FAULT_KEYWORDS):
        return IntentResult(intent="CREATE_TICKET", confidence=0.5, reason="故障描述兜底建单", source="rule")
    return IntentResult(intent="CHITCHAT", confidence=0.4, reason="未命中关键词", source="rule")


async def classify_intent(message: str) -> IntentResult:
    """返回意图、置信度、理由与来源（llm/rule）。"""
    try:
        content = await ainvoke(
            INTENT_PROMPT.format(message=message),
            json_mode=True,
            max_tokens=config.INTENT_MAX_TOKENS,
        )
        data = parse_json(content)
        if not data:
            raise ValueError(f"模型未返回合法 JSON：{content[:120]}")
        intent = str(data.get("intent", "")).strip().upper()
        if intent not in VALID_INTENTS:
            raise ValueError(f"未知意图：{intent}")
        try:
            confidence = float(data.get("confidence", 0.7))
        except (TypeError, ValueError):
            confidence = 0.7
        return IntentResult(
            intent=intent,  # type: ignore[arg-type]
            confidence=min(max(confidence, 0.0), 1.0),
            reason=str(data.get("reason", ""))[:50],
            source="llm",
        )
    except Exception as exc:  # 模型超时、JSON 解析失败等统一降级
        logger.warning("意图识别降级为规则匹配：%r", exc)
        return _rule_classify(message)
