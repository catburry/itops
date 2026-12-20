package com.itops.agent.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itops.agent.entity.Ticket;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

public interface TicketMapper extends BaseMapper<Ticket> {

    /**
     * 查询指定前缀下最大的工单号，包含已逻辑删除的记录。
     * 逻辑删除的工单仍占用 ticket_no 唯一索引，必须算进序号，否则会生成重复单号导致新增失败。
     */
    @Select("SELECT MAX(ticket_no) FROM ticket WHERE ticket_no LIKE CONCAT(#{prefix}, '%')")
    String selectMaxNoByPrefix(@Param("prefix") String prefix);

    /**
     * 按幂等键查询工单，包含已逻辑删除的记录。
     * 并发建单撞唯一索引后用它兜底：普通查询会被逻辑删除过滤，且快照读可能看不到刚提交的记录，
     * 这里用 FOR UPDATE 做当前读。
     */
    @Select("SELECT * FROM ticket WHERE request_id = #{requestId} LIMIT 1 FOR UPDATE")
    Ticket selectByRequestIdForUpdate(@Param("requestId") String requestId);
}
