package com.itops.agent.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itops.agent.common.BusinessException;
import com.itops.agent.dto.TicketCreateDTO;
import com.itops.agent.dto.TicketQueryDTO;
import com.itops.agent.entity.SysUser;
import com.itops.agent.entity.Ticket;
import com.itops.agent.entity.TicketComment;
import com.itops.agent.mapper.SysUserMapper;
import com.itops.agent.mapper.TicketCommentMapper;
import com.itops.agent.mapper.TicketMapper;
import com.itops.agent.support.CurrentUser;
import com.itops.agent.vo.CommentVO;
import com.itops.agent.vo.TicketDetailVO;
import com.itops.agent.vo.TicketVO;
import com.itops.agent.vo.UserVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 工单主流程：创建、查询、分配、状态流转、回复、删除。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class TicketService {

    private static final Set<String> CATEGORIES = Set.of("NETWORK", "HARDWARE", "SOFTWARE", "ACCOUNT", "OTHER");
    private static final Set<String> PRIORITIES = Set.of("LOW", "MEDIUM", "HIGH", "URGENT");
    private static final Set<String> STATUSES = Set.of("PENDING", "IN_PROGRESS", "RESOLVED", "CLOSED");
    private static final Map<String, String> STATUS_NAMES = Map.of(
            "PENDING", "待处理", "IN_PROGRESS", "处理中", "RESOLVED", "已解决", "CLOSED", "已关闭");

    /** 合法的状态流转：源状态 -> 允许的目标状态，已关闭为终态，不允许再变更。 */
    private static final Map<String, Set<String>> TRANSITIONS = Map.of(
            "PENDING", Set.of("IN_PROGRESS", "RESOLVED", "CLOSED"),
            "IN_PROGRESS", Set.of("PENDING", "RESOLVED", "CLOSED"),
            "RESOLVED", Set.of("IN_PROGRESS", "CLOSED"),
            "CLOSED", Set.of());

    /** 判断状态流转是否落在白名单内，业务逻辑与单元测试共用同一份规则。 */
    static boolean canTransit(String from, String to) {
        return TRANSITIONS.getOrDefault(from, Set.of()).contains(to);
    }

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");

    /** 幂等结果缓存前缀与有效期，Redis 只是加速层，最终一致性由 request_id 唯一索引保证 */
    private static final String IDEM_KEY_PREFIX = "itops:idem:ticket:";
    private static final Duration IDEM_TTL = Duration.ofHours(24);
    /** 工单号按天自增的 Redis key 前缀，与数据库 MAX 兜底形成两层保障 */
    private static final String TICKET_SEQ_KEY_PREFIX = "itops:ticket:seq:";
    private static final Duration TICKET_SEQ_TTL = Duration.ofDays(2);

    private final TicketMapper ticketMapper;
    private final TicketCommentMapper commentMapper;
    private final SysUserMapper userMapper;
    private final CurrentUser currentUser;
    private final StringRedisTemplate redisTemplate;

    @Transactional
    public TicketVO create(TicketCreateDTO dto) {
        SysUser me = currentUser.get();
        String requestId = StringUtils.hasText(dto.getRequestId()) ? dto.getRequestId().trim() : null;
        if (requestId != null) {
            Ticket cached = findByIdemCache(me.getId(), requestId);
            if (cached != null) {
                return toVO(cached, namesOfTickets(List.of(cached)));
            }
            Ticket existing = ticketMapper.selectOne(new LambdaQueryWrapper<Ticket>()
                    .eq(Ticket::getRequestId, requestId)
                    .last("limit 1"));
            if (existing != null) {
                return toVO(existing, namesOfTickets(List.of(existing)));
            }
        }
        Ticket ticket = new Ticket();
        ticket.setRequestId(requestId);
        ticket.setTitle(dto.getTitle().trim());
        ticket.setContent(dto.getContent().trim());
        ticket.setCategory(normalize(dto.getCategory(), "OTHER", CATEGORIES, "工单分类"));
        ticket.setPriority(normalize(dto.getPriority(), "MEDIUM", PRIORITIES, "优先级"));
        ticket.setStatus("PENDING");
        ticket.setCreatorId(me.getId());
        try {
            insertWithTicketNo(ticket);
        } catch (DuplicateKeyException ex) {
            // 并发首次请求同时通过前置检查时，唯一索引只放行一个，另一个回到这里取回已建工单
            Ticket duplicated = requestId == null ? null : ticketMapper.selectByRequestIdForUpdate(requestId);
            if (duplicated == null) {
                throw ex;
            }
            if (Integer.valueOf(1).equals(duplicated.getDeleted())) {
                throw new BusinessException(409, "该指令对应的工单已被删除，请修改描述后重试");
            }
            return toVO(duplicated, namesOfTickets(List.of(duplicated)));
        }
        if (requestId != null) {
            cacheIdemResult(me.getId(), requestId, ticket.getId());
        }
        return toVO(ticket, Map.of(me.getId(), displayName(me)));
    }

    /**
     * 幂等结果缓存命中时直接返回工单，省一次数据库查询。
     * 缓存失效或被清理时回退到数据库查询，正确性由 request_id 唯一索引兜底。
     */
    private Ticket findByIdemCache(Long userId, String requestId) {
        try {
            String ticketId = redisTemplate.opsForValue().get(idemKey(userId, requestId));
            return ticketId == null ? null : ticketMapper.selectById(Long.valueOf(ticketId));
        } catch (Exception ex) {
            log.warn("读取工单幂等缓存失败，回退数据库：{}", ex.getMessage());
            return null;
        }
    }

    private void cacheIdemResult(Long userId, String requestId, Long ticketId) {
        try {
            redisTemplate.opsForValue().set(idemKey(userId, requestId), String.valueOf(ticketId), IDEM_TTL);
        } catch (Exception ex) {
            log.warn("写入工单幂等缓存失败，不影响主流程：{}", ex.getMessage());
        }
    }

    private String idemKey(Long userId, String requestId) {
        return IDEM_KEY_PREFIX + userId + ":" + requestId;
    }

    public Page<TicketVO> page(TicketQueryDTO query) {
        SysUser me = currentUser.get();
        long current = Math.max(query.getPage(), 1);
        long size = Math.min(Math.max(query.getSize(), 1), 50);

        LambdaQueryWrapper<Ticket> wrapper = new LambdaQueryWrapper<>();
        if (!currentUser.isStaff() || Boolean.TRUE.equals(query.getMine())) {
            wrapper.eq(Ticket::getCreatorId, me.getId());
        }
        if (StringUtils.hasText(query.getStatus())) {
            wrapper.eq(Ticket::getStatus, normalize(query.getStatus(), "PENDING", STATUSES, "工单状态"));
        }
        if (StringUtils.hasText(query.getKeyword())) {
            String keyword = query.getKeyword().trim();
            wrapper.and(w -> w.like(Ticket::getTitle, keyword).or().like(Ticket::getContent, keyword));
        }
        wrapper.orderByDesc(Ticket::getCreateTime);

        Page<Ticket> page = ticketMapper.selectPage(new Page<>(current, size), wrapper);
        Map<Long, String> names = namesOfTickets(page.getRecords());
        Page<TicketVO> result = new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
        result.setRecords(page.getRecords().stream().map(t -> toVO(t, names)).toList());
        return result;
    }

    public List<UserVO> listAgents() {
        return userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                        .in(SysUser::getRole, CurrentUser.ROLE_ADMIN, CurrentUser.ROLE_AGENT)
                        .eq(SysUser::getStatus, 1)
                        .orderByAsc(SysUser::getId))
                .stream()
                .map(AuthService::toUserVO)
                .toList();
    }

    /**
     * 按工单号查询，供 AI 工具回调使用。员工仍然只能看到自己创建的工单。
     */
    public TicketVO byNo(String ticketNo) {
        if (!StringUtils.hasText(ticketNo)) {
            throw new BusinessException(404, "工单不存在");
        }
        Ticket ticket = ticketMapper.selectOne(new LambdaQueryWrapper<Ticket>()
                .eq(Ticket::getTicketNo, ticketNo.trim().toUpperCase()));
        if (ticket == null) {
            throw new BusinessException(404, "工单不存在");
        }
        if (!currentUser.isStaff() && !Objects.equals(ticket.getCreatorId(), currentUser.get().getId())) {
            throw new BusinessException(403, "无权查看该工单");
        }
        return toVO(ticket, namesOfTickets(List.of(ticket)));
    }

    public TicketDetailVO detail(Long id) {
        Ticket ticket = requireVisible(id);
        List<TicketComment> comments = commentMapper.selectList(new LambdaQueryWrapper<TicketComment>()
                .eq(TicketComment::getTicketId, id)
                .orderByAsc(TicketComment::getCreateTime));

        Set<Long> ids = new HashSet<>();
        ids.add(ticket.getCreatorId());
        if (ticket.getAssigneeId() != null) {
            ids.add(ticket.getAssigneeId());
        }
        comments.stream().map(TicketComment::getUserId).filter(uid -> uid != null && uid > 0).forEach(ids::add);
        Map<Long, String> names = namesOfUsers(ids);

        TicketDetailVO vo = new TicketDetailVO();
        BeanUtils.copyProperties(ticket, vo);
        vo.setCreatorName(names.get(ticket.getCreatorId()));
        vo.setAssigneeName(ticket.getAssigneeId() == null ? null : names.get(ticket.getAssigneeId()));
        vo.setComments(comments.stream().map(c -> toCommentVO(c, names)).toList());
        return vo;
    }

    @Transactional
    public TicketVO updateStatus(Long id, String status) {
        if (!currentUser.isStaff()) {
            throw new BusinessException(403, "只有运维人员可以变更工单状态");
        }
        String target = normalize(status, "PENDING", STATUSES, "工单状态");
        Ticket ticket = requireTicket(id);
        if (target.equals(ticket.getStatus())) {
            return toVO(ticket, namesOfTickets(List.of(ticket)));
        }
        if (!canTransit(ticket.getStatus(), target)) {
            throw new BusinessException("工单不能从「" + STATUS_NAMES.get(ticket.getStatus())
                    + "」变更为「" + STATUS_NAMES.get(target) + "」");
        }

        String from = ticket.getStatus();
        LocalDateTime resolveTime = "RESOLVED".equals(target) || "CLOSED".equals(target)
                ? LocalDateTime.now() : null;
        // 带上旧状态做条件更新，状态被别人改过时影响行数为 0，避免覆盖
        int updated = ticketMapper.update(null, new LambdaUpdateWrapper<Ticket>()
                .eq(Ticket::getId, id)
                .eq(Ticket::getStatus, from)
                .set(Ticket::getStatus, target)
                .set(Ticket::getResolveTime, resolveTime));
        if (updated == 0) {
            throw new BusinessException(409, "工单状态已被他人修改，请刷新后重试");
        }

        addStatusComment(ticket, currentUser.get(), "状态变更为「" + STATUS_NAMES.get(target) + "」");
        return toVO(requireTicket(id), namesOfTickets(List.of(ticket)));
    }

    @Transactional
    public TicketVO assign(Long id, Long assigneeId) {
        if (!currentUser.isStaff()) {
            throw new BusinessException(403, "只有运维人员可以分配工单");
        }
        SysUser assignee = userMapper.selectById(assigneeId);
        if (assignee == null || !(CurrentUser.ROLE_ADMIN.equals(assignee.getRole())
                || CurrentUser.ROLE_AGENT.equals(assignee.getRole()))) {
            throw new BusinessException("处理人必须是运维人员");
        }
        Ticket ticket = requireTicket(id);
        if ("CLOSED".equals(ticket.getStatus())) {
            throw new BusinessException("已关闭的工单不能再分派");
        }
        String from = ticket.getStatus();
        String status = "PENDING".equals(from) ? "IN_PROGRESS" : from;

        int affected = ticketMapper.update(null, new LambdaUpdateWrapper<Ticket>()
                .eq(Ticket::getId, id)
                .eq(Ticket::getStatus, from)
                .set(Ticket::getAssigneeId, assigneeId)
                .set(Ticket::getStatus, status));
        if (affected == 0) {
            throw new BusinessException(409, "工单状态已被他人修改，请刷新后重试");
        }

        addStatusComment(ticket, currentUser.get(), "工单已分配给「" + displayName(assignee) + "」");
        Ticket updated = requireTicket(id);
        return toVO(updated, namesOfTickets(List.of(updated)));
    }

    @Transactional
    public CommentVO addComment(Long id, String content) {
        SysUser me = currentUser.get();
        requireVisible(id);
        TicketComment comment = new TicketComment();
        comment.setTicketId(id);
        comment.setUserId(me.getId());
        comment.setContent(content.trim());
        comment.setType("COMMENT");
        commentMapper.insert(comment);
        return toCommentVO(comment, Map.of(me.getId(), displayName(me)));
    }

    @Transactional
    public void delete(Long id) {
        Ticket ticket = requireTicket(id);
        SysUser me = currentUser.get();
        if (!CurrentUser.ROLE_ADMIN.equals(me.getRole())) {
            if (!Objects.equals(ticket.getCreatorId(), me.getId())) {
                throw new BusinessException(403, "无权删除该工单");
            }
            if (!"PENDING".equals(ticket.getStatus())) {
                throw new BusinessException("工单已进入处理流程，无法删除");
            }
        }
        ticketMapper.deleteById(id);
    }

    private Ticket requireTicket(Long id) {
        Ticket ticket = ticketMapper.selectById(id);
        if (ticket == null) {
            throw new BusinessException(404, "工单不存在");
        }
        return ticket;
    }

    private Ticket requireVisible(Long id) {
        Ticket ticket = requireTicket(id);
        if (!currentUser.isStaff() && !Objects.equals(ticket.getCreatorId(), currentUser.get().getId())) {
            throw new BusinessException(403, "无权查看该工单");
        }
        return ticket;
    }

    private void addStatusComment(Ticket ticket, SysUser operator, String content) {
        TicketComment comment = new TicketComment();
        comment.setTicketId(ticket.getId());
        comment.setUserId(operator.getId());
        comment.setContent(content);
        comment.setType("STATUS");
        commentMapper.insert(comment);
    }

    /**
     * 工单号规则：TK + 日期 + 四位流水，例如 TK202611240001。
     * 优先用 Redis 原子自增，避免并发下多个请求取到同一个 MAX；
     * Redis 不可用时回退到数据库 MAX+1，保证功能不中断。
     */
    private String nextTicketNo() {
        String day = LocalDate.now().format(DAY);
        String prefix = "TK" + day;
        String seqKey = TICKET_SEQ_KEY_PREFIX + day;
        try {
            Long seq = redisTemplate.opsForValue().increment(seqKey);
            if (seq != null) {
                // 当天第一次取号时，用数据库已有最大号做一次对齐，防止 Redis 被清空后从 1 重来
                if (seq == 1L) {
                    long dbMax = maxSeqFromDb(prefix);
                    if (dbMax > 0) {
                        redisTemplate.opsForValue().set(seqKey, String.valueOf(dbMax));
                        Long bumped = redisTemplate.opsForValue().increment(seqKey);
                        if (bumped != null) {
                            seq = bumped;
                        }
                    }
                }
                redisTemplate.expire(seqKey, TICKET_SEQ_TTL);
                return prefix + String.format("%04d", seq);
            }
        } catch (Exception ex) {
            log.warn("Redis 取号失败，回退数据库 MAX+1：{}", ex.getMessage());
        }
        return prefix + String.format("%04d", maxSeqFromDb(prefix) + 1);
    }

    /**
     * 取号后插入；Redis 与数据库短暂不一致时可能撞 ticket_no 唯一索引，
     * 此时重新取号重试，而不是直接把 500 抛给用户。
     */
    private void insertWithTicketNo(Ticket ticket) {
        for (int attempt = 0; attempt < 3; attempt++) {
            ticket.setTicketNo(nextTicketNo());
            try {
                ticketMapper.insert(ticket);
                return;
            } catch (DuplicateKeyException ex) {
                if (!isTicketNoConflict(ex)) {
                    throw ex;
                }
                log.warn("工单号 {} 已被占用，重新取号", ticket.getTicketNo());
            }
        }
        throw new BusinessException(503, "工单号生成冲突，请稍后重试");
    }

    private boolean isTicketNoConflict(DuplicateKeyException ex) {
        String message = ex.getMessage() == null ? "" : ex.getMessage();
        return message.contains("uk_ticket_no");
    }

    private long maxSeqFromDb(String prefix) {
        String last = ticketMapper.selectMaxNoByPrefix(prefix);
        if (last == null || last.length() <= prefix.length()) {
            return 0L;
        }
        try {
            return Long.parseLong(last.substring(prefix.length()));
        } catch (NumberFormatException ignored) {
            return 0L;
        }
    }

    private String normalize(String value, String defaultValue, Set<String> allowed, String label) {
        if (!StringUtils.hasText(value)) {
            return defaultValue;
        }
        String normalized = value.trim().toUpperCase();
        if (!allowed.contains(normalized)) {
            throw new BusinessException(label + "取值不合法");
        }
        return normalized;
    }

    private Map<Long, String> namesOfTickets(Collection<Ticket> tickets) {
        Set<Long> ids = new HashSet<>();
        tickets.forEach(t -> {
            if (t.getCreatorId() != null) {
                ids.add(t.getCreatorId());
            }
            if (t.getAssigneeId() != null) {
                ids.add(t.getAssigneeId());
            }
        });
        return namesOfUsers(ids);
    }

    private Map<Long, String> namesOfUsers(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        return userMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(SysUser::getId, this::displayName));
    }

    private String displayName(SysUser user) {
        return StringUtils.hasText(user.getRealName()) ? user.getRealName() : user.getUsername();
    }

    private TicketVO toVO(Ticket ticket, Map<Long, String> names) {
        TicketVO vo = new TicketVO();
        BeanUtils.copyProperties(ticket, vo);
        vo.setCreatorName(names.get(ticket.getCreatorId()));
        vo.setAssigneeName(ticket.getAssigneeId() == null ? null : names.get(ticket.getAssigneeId()));
        return vo;
    }

    private CommentVO toCommentVO(TicketComment comment, Map<Long, String> names) {
        CommentVO vo = new CommentVO();
        BeanUtils.copyProperties(comment, vo);
        vo.setUserName(comment.getUserId() != null && comment.getUserId() == 0
                ? "AI 助手" : names.getOrDefault(comment.getUserId(), "未知用户"));
        return vo;
    }
}
