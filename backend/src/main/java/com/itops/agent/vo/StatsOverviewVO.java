package com.itops.agent.vo;

import lombok.Data;

import java.util.List;

/**
 * 统计看板聚合数据：工单概览、分布、趋势，以及 AI 与知识库运行情况。
 */
@Data
public class StatsOverviewVO {

    /** ALL 全量 / MINE 仅本人 */
    private String scope;

    private TicketStats tickets;

    private List<ChartPoint> byStatus;

    private List<ChartPoint> byPriority;

    private List<ChartPoint> byCategory;

    private List<TrendPoint> trend;

    private AiStats ai;

    private KbStats kb;

    @Data
    public static class TicketStats {
        private long total;
        private long pending;
        private long inProgress;
        private long resolved;
        private long closed;
        /** 需要我处理的工单：运维看指派给我且未结束，员工看自己未结束的工单 */
        private long myTodo;
    }

    @Data
    public static class ChartPoint {
        private String key;
        private long count;

        public ChartPoint(String key, long count) {
            this.key = key;
            this.count = count;
        }
    }

    @Data
    public static class TrendPoint {
        private String date;
        private String label;
        private long count;

        public TrendPoint(String date, String label, long count) {
            this.date = date;
            this.label = label;
            this.count = count;
        }
    }

    @Data
    public static class AiStats {
        private long total;
        private long degraded;
        private long today;
    }

    @Data
    public static class KbStats {
        private boolean available;
        private String mode;
        private long documents;
        private long chunks;
        private String message;
    }
}
