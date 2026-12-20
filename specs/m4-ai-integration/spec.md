# 里程碑 4：Java ↔ Python 打通 + 真实降级熔断 + 前端 AI 对话框

> 状态：已实施并通过验收（2026-11-24）　｜　范围：M4　｜　依赖：M1~M3 已完成并运行中

## 1. 背景与目标

M3 已让 Python AI 服务（FastAPI + LangChain + Ollama `qwen2.5:3b`）可独立完成「意图识别 → 参数抽取 → 工单工具 → 回复」，但工单写入的是**进程内内存仓库**，与 Java/MySQL 主业务割裂。M4 要把 AI 变成真正可用的产品能力：

1. 前端只与 Java（8080）通信，由 Java 透传 Sa-Token 身份调用 Python（8000）。
2. AI 工具改为调用 Java 工单接口，数据落 MySQL；Java 不可达时降级回内存仓库，保证演示不崩。
3. Python 不可达/超时/连续失败时，Java 侧真实熔断（3 次失败 → 30s → 半开探测），返回 HTTP 200 + `degraded=true` + 可操作话术，不抛 500。
4. 工单列表与详情页出现 AI 助手抽屉：消息气泡、执行轨迹、建单成功可跳详情、降级提示。
5. 健康检查暴露 AI/熔断状态，便于排障与作品集展示。

## 2. 现状事实（已核对）

| 位置 | 现状 |
| --- | --- |
| `ai-service/app/tools.py` | 工具为同步函数，仅写 `memory_store.store`；`ToolContext` 无 token |
| `ai-service/app/agent.py` | `execute_tool(...)` 同步调用，`ChatResponse` 无 degraded |
| `ai-service/app/schemas.py` | `ChatRequest` 已有 `user_id/user_name/role/session_id` |
| `ai-service/app/api/chat.py` | 只读 body，不读 `Authorization` |
| `ai-service/app/main.py` | `/api/v1/health` 仅探测 Ollama/Milvus |
| `TicketService.page()` | 员工自动限定 `creator_id`；支持 `keyword/page/size/mine` |
| `TicketService.detail()` | 通过 `requireVisible()` 做「员工仅自己」校验 |
| `TicketController` | 无按工单号查询接口 |
| `application.yml` | 无 AI 服务地址/超时配置 |
| `sql/schema.sql` | **已包含 `ai_chat_log` 表**（request_id 唯一、degraded、latency_ms 等），无需改表 |
| `HealthController` | 仅 DB 健康，无 AI 状态 |
| `frontend/src/api/index.js` | `ticketApi` 走 `/api` 代理；另有直连 Python 的 `getAiHealth` |
| `TicketList.vue / TicketDetail.vue` | 无 AI 入口 |

端口契约：前端 5173 / Java 8080 / Python 8000 / MySQL 3306 / Milvus 19530。

## 3. 目标架构与接口契约

```
Browser ──(Sa-Token)──> Java /api/ai/chat ──(RestClient + 原样 Authorization)──> Python /api/v1/chat
                              │                                                      │
                              └────────────── MySQL(ai_chat_log)                     └──工具──> Java /api/tickets
                                                                                          └──(失败)──> 内存仓库
```

### 3.1 Java 新增接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/ai/chat` | 入参 `{message, sessionId?}`；返回 `AiChatResult` |
| GET | `/api/ai/status` | 熔断状态、失败次数、AI 服务地址 |
| GET | `/api/tickets/by-no/{ticketNo}` | 按工单号精确查询，员工仅自己能看（复用可见性规则） |

`AiChatResult` 字段（与 Python 响应字段保持一致，snake_case 用 `@JsonProperty` 映射）：
`sessionId, reply, intent(Map), toolCall(Map), steps(List<Map>), elapsedMs, model, degraded, source`。

降级响应示例（HTTP 200）：

```json
{
  "code": 0,
  "data": {
    "sessionId": "xxx",
    "reply": "智能助手暂时不可用，已自动降级。你可以点击右上角「新建工单」手工提交，或稍后再试。",
    "intent": { "intent": "DEGRADED", "confidence": 0, "reason": "AI 服务不可用", "source": "fallback" },
    "steps": [],
    "degraded": true,
    "source": "fallback"
  }
}
```

### 3.2 Python 对外契约

`POST /api/v1/chat`：
- Header：`Authorization: Bearer <token>`（可选；缺失时工具走内存仓库）
- Body：`{message, session_id?, user_id?, user_name?, role?}`
- Response 增加 `degraded: bool`。

工具结果统一增加：
- `source`: `"java"`（真实落库）或 `"memory"`（降级）
- `degraded`: `true` 仅当本次降级
- `id`: Java 工单主键或内存记录 ID（供前端跳详情）

## 4. 改动清单（决策完成）

### 4.1 Java（backend）

1. **`service/TicketService.java`** 新增：
   ```java
   public TicketVO byNo(String ticketNo)
   ```
   - `ticketNo` 去空格转大写；
   - `selectOne(eq(Ticket::getTicketNo, no))`，为空 → `BusinessException(404, "工单不存在")`；
   - 非 staff 且 `creatorId != me.id` → `BusinessException(403, "无权查看该工单")`；
   - 复用 `toVO(ticket, namesOfTickets(...))`。
2. **`controller/TicketController.java`** 新增 `@GetMapping("/by-no/{ticketNo}")`，调用 `ticketService.byNo(ticketNo)`。
3. **`config/AiConfig.java`（新增）**：`RestClient aiRestClient`，`baseUrl=${ai.base-url}`，连接/读取超时由 `SimpleClientHttpRequestFactory` 设置（int 毫秒）。
4. **`service/AiCircuitBreaker.java`（新增，@Component）**：
   - 状态机 `CLOSED / OPEN / HALF_OPEN`，字段 `failures / openUntil / halfOpenProbe`；
   - `tryAcquire()`：OPEN 且未到期 → false；到期且无探测 → 放行一个探测；
   - `onSuccess()` 清零复位；`onFailure()` 累计 3 次开 30s，半开探测失败立即重新熔断；
   - `status()` 返回 `state/failures/openRemainingMs`；
   - 阈值与窗口用 `@Value("${ai.failure-threshold:3}")`、`@Value("${ai.open-ms:30000}")`。
5. **`entity/AiChatLog.java` + `mapper/AiChatLogMapper.java`（新增）**：映射既有 `ai_chat_log`，`createTime` 交给数据库默认值；写入失败只记 warn，不影响接口。
6. **`dto/AiChatDTO.java`（新增）**：`@NotBlank @Size(max=1000) message`；`@Size(max=64) sessionId`。
7. **`vo/AiChatResult.java`（新增）**：按 3.1 字段定义，`@JsonIgnoreProperties(ignoreUnknown=true)`，`intent/toolCall/steps` 用 `Map/List<Map>` 避免过度建模。
8. **`service/AiService.java`（新增）**：
   - 取 `CurrentUser.get()`；`requestId=UUID`；
   - `breaker.tryAcquire()` 失败 → 直接返回降级结果（不发请求）；
   - 组装 body：`message/session_id/user_id/user_name/role`，header 原样带 `Authorization`；
   - `POST {ai.base-url}/api/v1/chat`，读为 `AiChatResult`；
   - 成功 `breaker.onSuccess()`；任何 `RestClientException/超时` → `breaker.onFailure()` + 降级结果；
   - 统一落 `ai_chat_log`：`question/answer/tools_used/degraded/latency_ms/ticket_id`（`ticket_id` 取 `toolCall.result.id`，缺省 null）；
   - 降级话术包含「手动新建工单」指引；`source=fallback`，`intent.intent=DEGRADED`。
9. **`controller/AiChatController.java`（新增）**：`POST /api/ai/chat`、`GET /api/ai/status`；聊天接口显式接收 `@RequestHeader("Authorization")` 并透传。
10. **`controller/HealthController.java`**：注入熔断器，`data.put("ai", breaker.status())`。
11. **`application.yml`** 增加 `ai` 配置段（base-url / connect-timeout-ms / read-timeout-ms / failure-threshold / open-ms）。

### 4.2 Python（ai-service）

1. **`app/config.py`**：新增 `JAVA_TIMEOUT = 5`（秒）。
2. **`app/java_client.py`（新增）**：
   - `class JavaApiError(Exception)` 携带 `status` 与 `message`；
   - `create_ticket(token, title, content, category, priority) -> dict`
   - `get_ticket_by_no(token, ticket_no) -> dict`
   - `search_tickets(token, keyword, mine, size=5) -> list[dict]`
   - 统一 `httpx.AsyncClient(timeout=JAVA_TIMEOUT)`，解析 `ApiResult`：HTTP 非 2xx / `code != 0` 抛 `JavaApiError`。
3. **`app/tools.py`**：
   - `ToolContext` 增加 `token: str | None = None`；
   - 新增 `_brief_from_java(vo)` 与统一字段（含 `id`、`source`）；
   - `create_ticket/query_ticket` 改 `async`：有 token 先走 Java，`JavaApiError` 或网络异常 → 落内存并标 `degraded=true, source="memory"`；
   - 工单号查询：Java 404 视为「未找到」（`source=java`，非降级），401/403/网络/5xx 才降级；
   - `execute_tool` 改 `async`。
4. **`app/agent.py`**：`await execute_tool(...)`；汇总 `degraded`（任一工具结果 `degraded` 为真）；响应回填。
5. **`app/schemas.py`**：`ChatResponse` 增加 `degraded: bool = False`。
6. **`app/api/chat.py`**：`Header(default=None)` 读取 `Authorization`，传给 `handle_chat(req, token)`。
7. **`app/api/tools.py`**：`call_tool` 改 `async` 并 `await`；支持可选 `Authorization` 头。
8. **`app/main.py`**：版本升 `0.3.0`；健康检查增加 `java: UP/DOWN`（TCP 探测 `JAVA_BASE_URL`）。

### 4.3 前端（frontend）

1. **`src/api/index.js`**：新增 `aiApi = { chat(data), status() }`（走 `/api` 代理，自动带 token）；保留 `getAiHealth`。
2. **`src/components/AiAssistant.vue`（新增）**：
   - 右下角悬浮按钮 + `el-drawer`（420px）；
   - 消息气泡（用户右 / 助手左）、加载态、空态引导、快捷提问 chips；
   - 助手消息下方折叠「执行轨迹」：`intent/intent.reason`、`steps[].name/detail/elapsed_ms`、`toolCall.name/arguments/success`；
   - 建单成功展示「查看工单」按钮：优先用 `toolCall.result.id` 跳 `/tickets/:id`；无 id 时展示工单号文本；
   - `degraded=true` 显示 `el-alert` 降级提示；
   - props：`ticketNo?`（详情页提供上下文，增加「查询该工单进度」chip）；
   - `emit('created')` 供父组件刷新列表。
3. **`src/views/TicketList.vue`**：引入 `<AiAssistant @created="load" />`。
4. **`src/views/TicketDetail.vue`**：引入 `<AiAssistant :ticket-no="detail?.ticketNo" @created="load" />`。

## 5. 验收用例

| # | 场景 | 预期 |
| --- | --- | --- |
| 1 | 员工登录后 AI 说「办公室电脑连不上 WiFi，帮我建单」 | `toolCall.result.source=java`，MySQL `ticket` 新增记录；`ai_chat_log` 新增 1 行 |
| 2 | 同一员工用 AI 查询他人工单号 | 提示未找到/无权，不泄露他人数据 |
| 3 | 直接 `POST :8000/api/v1/chat` 不带 token | 工具写内存仓库，`source=memory`，接口 200 |
| 4 | 停掉 Python，连续调用 `/api/ai/chat` 3 次 | 返回 200 + `degraded=true`；`/api/ai/status` 为 `OPEN`；恢复 Python 后探测转 `CLOSED` |
| 5 | 浏览器登录后打开 AI 抽屉提问/建单 | 气泡正常、轨迹可展开、建单可跳详情、列表自动刷新 |

构建与重启命令：
- 后端：`mvn -s tools\maven-settings.xml -f backend\pom.xml clean package -DskipTests`，重启 jar。
- Python：重启 `uvicorn app.main:app --host 127.0.0.1 --port 8000`。
- 前端：Vite 热更新，无需重启。

## 6. 风险与约束

- **不影响 M1~M3 验收**：无 token 直调 Python 仍可用（内存降级）。
- **无共享密钥**：Python 不解析 token，只透传；权限判定始终在 Java。
- **AI 延迟**：本地 3B 模型可能 5~30s，Java 读超时 30s；超时会触发熔断，属预期降级，不是 500。
- **数据库**：`ai_chat_log` 已在 `schema.sql` 中，当前库若缺表需执行建表语句（验收前确认）。
- **不改表结构、不改端口**。
