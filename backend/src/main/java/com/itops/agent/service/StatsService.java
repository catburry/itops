package com.itops.agent.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.itops.agent.entity.AiChatLog;
import com.itops.agent.entity.SysUser;
import com.itops.agent.entity.Ticket;
import com.itops.agent.mapper.AiChatLogMapper;
import com.itops.agent.mapper.TicketMapper;
import com.itops.agent.support.CurrentUser;
import com.itops.agent.vo.StatsOverviewVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 统计看板：按当前角色聚合工单、AI 调用与知识库数据。
 * 运维侧看全量，员工只看自己创建的工单和自己的 AI 对话。
 */
@Service
@RequiredArgsConstructor
public class StatsService {

    private static final List<String> STATUS_ORDER = List.of("PENDING", "IN_PROGRESS", "RESOLVED", "CLOSED");
    private static final List<String> PRIORITY_ORDER = List.of("LOW", "MEDIUM", "HIGH", "URGENT");
    private static final List<String> CATEGORY_ORDER = List.of("NETWORK", "HARDWARE", "SOFTWARE", "ACCOUNT", "OTHER");
    private static final DateTimeFormatter DAY_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DAY_LABEL = DateTimeFormatter.ofPattern("MM-dd");
    private static final int TREND_DAYS = 7;

    private final TicketMapper ticketMapper;
    private final AiChatLogMapper chatLogMapper;
    private final AiService aiService;
    private final CurrentUser currentUser;

    public StatsOverviewVO overview() {
        SysUser me = currentUser.get();
        boolean staff = CurrentUser.ROLE_ADMIN.equals(me.getRole()) || CurrentUser.ROLE_AGENT.equals(me.getRole());

        StatsOverviewVO vo = new StatsOverviewVO();
        vo.setScope(staff ? "ALL" : "MINE");

        List<Ticket> tickets = ticketMapper.selectList(ticketScope(me, staff));
        vo.setTickets(buildTicketStats(tickets, me, staff));
        vo.setByStatus(buildDistribution(tickets, Ticket::getStatus, STATUS_ORDER));
        vo.setByPriority(buildDistribution(tickets, Ticket::getPriority, PRIORITY_ORDER));
        vo.setByCategory(buildDistribution(tickets, Ticket::getCategory, CATEGORY_ORDER));
        vo.setTrend(buildTrend(tickets));
        vo.setAi(buildAiStats(me, staff));
        vo.setKb(buildKbStats());
        return vo;
    }

    private LambdaQueryWrapper<Ticket> ticketScope(SysUser me, boolean staff) {
        LambdaQueryWrapper<Ticket> wrapper = new LambdaQueryWrapper<>();
        if (!staff) {
            wrapper.eq(Ticket::getCreatorId, me.getId());
        }
        return wrapper;
    }

    private StatsOverviewVO.TicketStats buildTicketStats(List<Ticket> tickets, SysUser me, boolean staff) {
        Map<String, Long> counts = countBy(tickets, Ticket::getStatus);

        StatsOverviewVO.TicketStats stats = new StatsOverviewVO.TicketStats();
        stats.setTotal(tickets.size());
        stats.setPending(counts.getOrDefault("PENDING", 0L));
        stats.setInProgress(counts.getOrDefault("IN_PROGRESS", 0L));
        stats.setResolved(counts.getOrDefault("RESOLVED", 0L));
        stats.setClosed(counts.getOrDefault("CLOSED", 0L));
        stats.setMyTodo(tickets.stream().filter(t -> isOpen(t.getStatus())).filter(t -> {
            if (staff) {
                return me.getId().equals(t.getAssigneeId());
            }
            return me.getId().equals(t.getCreatorId());
        }).count());
        return stats;
    }

    private boolean isOpen(String status) {
        return "PENDING".equals(status) || "IN_PROGRESS".equals(status);
    }

    private <T> Map<String, Long> countBy(List<T> list, java.util.function.Function<T, String> keyGetter) {
        Map<String, Long> counts = new HashMap<>();
        for (T item : list) {
            String key = keyGetter.apply(item);
            if (key != null) {
                counts.merge(key, 1L, Long::sum);
            }
        }
        return counts;
    }

    private <T> List<StatsOverviewVO.ChartPoint> buildDistribution(
            List<T> list, java.util.function.Function<T, String> keyGetter, List<String> order) {
        Map<String, Long> counts = countBy(list, keyGetter);
        List<StatsOverviewVO.ChartPoint> points = new ArrayList<>();
        for (String key : order) {
            points.add(new StatsOverviewVO.ChartPoint(key, counts.getOrDefault(key, 0L)));
        }
        return points;
    }

    private List<StatsOverviewVO.TrendPoint> buildTrend(List<Ticket> tickets) {
        Map<LocalDate, Long> daily = new HashMap<>();
        for (Ticket ticket : tickets) {
            LocalDateTime createTime = ticket.getCreateTime();
            if (createTime != null) {
                daily.merge(createTime.toLocalDate(), 1L, Long::sum);
            }
        }

        LocalDate today = LocalDate.now();
        List<StatsOverviewVO.TrendPoint> trend = new ArrayList<>();
        for (int i = TREND_DAYS - 1; i >= 0; i--) {
            LocalDate day = today.minusDays(i);
            trend.add(new StatsOverviewVO.TrendPoint(
                    day.format(DAY_DATE), day.format(DAY_LABEL), daily.getOrDefault(day, 0L)));
        }
        return trend;
    }

    private StatsOverviewVO.AiStats buildAiStats(SysUser me, boolean staff) {
        StatsOverviewVO.AiStats ai = new StatsOverviewVO.AiStats();
        ai.setTotal(chatLogMapper.selectCount(logScope(me, staff)));
        ai.setDegraded(chatLogMapper.selectCount(logScope(me, staff).eq(AiChatLog::getDegraded, 1)));
        ai.setToday(chatLogMapper.selectCount(logScope(me, staff)
                .ge(AiChatLog::getCreateTime, LocalDate.now().atStartOfDay())));
        return ai;
    }

    private LambdaQueryWrapper<AiChatLog> logScope(SysUser me, boolean staff) {
        LambdaQueryWrapper<AiChatLog> wrapper = new LambdaQueryWrapper<>();
        if (!staff) {
            wrapper.eq(AiChatLog::getUserId, me.getId());
        }
        return wrapper;
    }

    private StatsOverviewVO.KbStats buildKbStats() {
        Map<String, Object> raw = aiService.kbStatus();
        StatsOverviewVO.KbStats kb = new StatsOverviewVO.KbStats();
        kb.setAvailable(!Boolean.FALSE.equals(raw.get("available")));
        kb.setMode(text(raw.get("mode")));
        kb.setDocuments(number(raw.get("documents")));
        kb.setChunks(number(raw.get("chunks")));
        kb.setMessage(text(raw.get("message")));
        return kb;
    }

    private String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private long number(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }
}
