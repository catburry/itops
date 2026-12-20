# 里程碑 4 任务清单

> 对应规格：[spec.md](./spec.md)。按依赖顺序执行，每项完成即验证。
> 实施状态：全部完成（2026-11-24）。

## T1 Java：按工单号查询接口

- [x] `TicketService` 新增 `byNo(String ticketNo)`：去空格转大写、404 不存在、员工仅本人可见
- [x] `TicketController` 新增 `GET /api/tickets/by-no/{ticketNo}`
- [x] 验证：admin 可查任意工单；employee 查他人工单返回 403/404，查自己的返回详情

**验收结果**：admin 查 0002 返回创建人；employee 查 0002 返回 `403 无权查看该工单`，查 0003 正常返回。

## T2 Python：Java 客户端与工具改造

- [x] 新增 `app/java_client.py`：`JavaApiError` + `create_ticket` / `get_ticket_by_no` / `search_tickets`
- [x] `app/config.py` 增加 `JAVA_TIMEOUT=5`
- [x] `app/tools.py`：`ToolContext.token`；两个工具改 async、Java 优先、内存降级；结果带 `source/degraded/id`
- [x] `app/agent.py`：`await execute_tool`，汇总 `degraded`
- [x] `app/schemas.py`：`ChatResponse.degraded`
- [x] `app/api/chat.py`：读取 `Authorization` 并传入；`app/api/tools.py` 改 async
- [x] `app/main.py`：健康检查增加 `java` 状态，版本 0.3.0

**验收结果**：带 token 建单落 MySQL（TK202611240003/0004），工具结果 `source=java`；无 token 直调 Python 写入内存仓库，`source=memory`。

## T3 Java：AI 代理、熔断、日志、健康检查

- [x] 新增 `AiConfig`（RestClient，连接 2s / 读取 30s）
- [x] 新增 `AiCircuitBreaker`（3 次失败 / 30s / 半开单探测）
- [x] 新增 `AiChatLog`、`AiChatLogMapper`
- [x] 新增 `AiChatDTO`、`AiChatResult`
- [x] 新增 `AiService`：身份取当前用户、透传 token、成功/失败分支、落库日志、降级话术
- [x] 新增 `AiChatController`：`POST /api/ai/chat`、`GET /api/ai/status`
- [x] `HealthController` 增加 `ai` 熔断状态；`application.yml` 增加 `ai.*`

**验收结果**：Python 停机后连续 3 次失败转 `OPEN`、第 4 次毫秒级降级返回 200；恢复后 `HALF_OPEN` 探测成功转 `CLOSED`；`ai_chat_log` 已写入建单与查询记录。

## T4 前端：AI 助手抽屉

- [x] `src/api/index.js` 增加 `aiApi.chat/status`
- [x] 新增 `src/components/AiAssistant.vue`：悬浮按钮、抽屉、气泡、快捷问题、执行轨迹折叠、降级提示、建单跳详情
- [x] `TicketList.vue` 接入组件并在建单后 `load()`
- [x] `TicketDetail.vue` 接入组件并传 `ticketNo`

**验收结果**：浏览器验证通过——登录后打开抽屉、查询工单得到回复与「执行轨迹」；AI 建单 TK202611240004 后「查看工单」跳转 `/tickets/4` 详情正确。

## T5 端到端验收与回归

- [x] 重新构建后端 jar 并重启；重启 Python 服务
- [x] 用例 1~5（见规格第 5 节）全部通过
- [x] 回归 M2：登录、建单、状态流转、评论正常
- [x] 回归 M3：无 token 直调 Python 仍可用（内存降级）

**验收结果**：工单 0004 状态流转 `PENDING → IN_PROGRESS`、评论新增成功；Java/Python 健康检查均正常（ai=CLOSED、java=UP）。

## 执行顺序

T1 → T2 → T3（可与 T4 并行）→ T4 → T5。T1/T2 完成前不要启动 T3 的联调，避免接口未就绪造成误判。
