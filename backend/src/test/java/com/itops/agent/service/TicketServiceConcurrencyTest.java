package com.itops.agent.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itops.agent.common.BusinessException;
import com.itops.agent.dto.TicketCreateDTO;
import com.itops.agent.entity.SysUser;
import com.itops.agent.entity.Ticket;
import com.itops.agent.mapper.SysUserMapper;
import com.itops.agent.mapper.TicketCommentMapper;
import com.itops.agent.mapper.TicketMapper;
import com.itops.agent.support.CurrentUser;
import com.itops.agent.vo.TicketVO;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 并发与幂等相关的服务层行为，全部使用 mock，不依赖 MySQL 和 Redis。
 */
@ExtendWith(MockitoExtension.class)
class TicketServiceConcurrencyTest {

    @Mock
    private TicketMapper ticketMapper;
    @Mock
    private TicketCommentMapper commentMapper;
    @Mock
    private SysUserMapper userMapper;
    @Mock
    private CurrentUser currentUser;
    @Mock
    private StringRedisTemplate redisTemplate;

    @InjectMocks
    private TicketService ticketService;

    /** 纯单元测试没有 MyBatis 扫描过程，这里手动初始化 Lambda 字段映射缓存。 */
    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, Ticket.class);
    }

    @Test
    void updateStatusReturns409WhenStateChangedByOthers() {
        when(currentUser.isStaff()).thenReturn(true);
        when(ticketMapper.selectById(1L)).thenReturn(ticket(1L, 2L, "PENDING"));
        // 条件更新影响行数为 0，说明旧状态已被别人改掉
        when(ticketMapper.update(isNull(), any())).thenReturn(0);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> ticketService.updateStatus(1L, "CLOSED"));

        assertEquals(409, ex.getCode());
        assertTrue(ex.getMessage().contains("已被他人修改"));
    }

    @Test
    void assignRejectsClosedTicket() {
        SysUser assignee = user(3L, CurrentUser.ROLE_AGENT, "运维乙");
        when(currentUser.isStaff()).thenReturn(true);
        when(userMapper.selectById(3L)).thenReturn(assignee);
        when(ticketMapper.selectById(1L)).thenReturn(ticket(1L, 2L, "CLOSED"));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> ticketService.assign(1L, 3L));

        assertTrue(ex.getMessage().contains("已关闭"));
        verify(ticketMapper, never()).update(any(), any());
    }

    @Test
    void createReturnsExistingTicketWhenUniqueKeyConflicts() {
        SysUser creator = user(2L, CurrentUser.ROLE_EMPLOYEE, "员工甲");
        when(currentUser.get()).thenReturn(creator);
        when(ticketMapper.selectOne(any())).thenReturn(null);
        when(ticketMapper.insert(any(Ticket.class)))
                .thenThrow(new DuplicateKeyException("uk_ticket_request"));

        Ticket existing = ticket(99L, 2L, "PENDING");
        existing.setRequestId("req-1");
        when(ticketMapper.selectByRequestIdForUpdate("req-1")).thenReturn(existing);
        when(userMapper.selectBatchIds(anyCollection())).thenReturn(List.of(creator));

        TicketCreateDTO dto = new TicketCreateDTO();
        dto.setTitle("网络故障");
        dto.setContent("三楼无法上网");
        dto.setRequestId("req-1");

        TicketVO vo = ticketService.create(dto);

        assertEquals(99L, vo.getId());
    }

    @Test
    void retriesWithNewNumberWhenTicketNoConflicts() {
        SysUser creator = user(2L, CurrentUser.ROLE_EMPLOYEE, "员工甲");
        when(currentUser.get()).thenReturn(creator);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(ops);
        // 第一次取到 0001，撞唯一索引后第二次取到 0002
        when(ops.increment(anyString())).thenReturn(1L, 2L);
        // 同一个 Ticket 对象会被复用，这里在插入时即时记录号码，避免捕获到被覆盖后的引用
        List<String> insertedNos = new ArrayList<>();
        when(ticketMapper.insert(any(Ticket.class))).thenAnswer(invocation -> {
            Ticket arg = invocation.getArgument(0);
            insertedNos.add(arg.getTicketNo());
            if (insertedNos.size() == 1) {
                throw new DuplicateKeyException(
                        "Duplicate entry 'TK202612190001' for key 'uk_ticket_no'");
            }
            return 1;
        });

        TicketCreateDTO dto = new TicketCreateDTO();
        dto.setTitle("打印机故障");
        dto.setContent("三楼打印机无法打印");

        ticketService.create(dto);

        assertEquals(2, insertedNos.size());
        assertTrue(insertedNos.get(0).endsWith("0001"));
        assertTrue(insertedNos.get(1).endsWith("0002"));
    }

    private SysUser user(Long id, String role, String realName) {
        SysUser user = new SysUser();
        user.setId(id);
        user.setRole(role);
        user.setRealName(realName);
        user.setUsername("user" + id);
        user.setStatus(1);
        return user;
    }

    private Ticket ticket(Long id, Long creatorId, String status) {
        Ticket ticket = new Ticket();
        ticket.setId(id);
        ticket.setCreatorId(creatorId);
        ticket.setStatus(status);
        ticket.setTitle("测试工单");
        return ticket;
    }
}
