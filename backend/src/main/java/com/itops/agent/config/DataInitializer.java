package com.itops.agent.config;

import cn.dev33.satoken.secure.BCrypt;
import com.itops.agent.entity.SysUser;
import com.itops.agent.entity.Ticket;
import com.itops.agent.mapper.SysUserMapper;
import com.itops.agent.mapper.TicketMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 首次启动时写入演示账号与演示工单，保证开箱即有可展示的数据。
 * 已有数据时不会重复写入，避免覆盖真实使用记录。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DataInitializer implements ApplicationRunner {

    private static final String DEFAULT_PASSWORD = "123456";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final SysUserMapper sysUserMapper;
    private final TicketMapper ticketMapper;

    @Override
    public void run(ApplicationArguments args) {
        if (sysUserMapper.selectCount(null) == 0) {
            create("admin", "系统管理员", "ADMIN", "admin@itops.local");
            create("agent", "运维小王", "AGENT", "agent@itops.local");
            create("employee", "员工小李", "EMPLOYEE", "employee@itops.local");
            log.info("演示账号初始化完成：admin / agent / employee，初始密码均为 {}", DEFAULT_PASSWORD);
        }
        if (ticketMapper.selectCount(null) == 0) {
            seedTickets();
        }
    }

    private void create(String username, String realName, String role, String email) {
        SysUser user = new SysUser();
        user.setUsername(username);
        user.setPassword(BCrypt.hashpw(DEFAULT_PASSWORD, BCrypt.gensalt()));
        user.setRealName(realName);
        user.setRole(role);
        user.setEmail(email);
        user.setStatus(1);
        sysUserMapper.insert(user);
    }

    /**
     * 演示工单：分布在前 7 天，覆盖四种状态、五个分类与全部优先级。
     */
    private void seedTickets() {
        Map<String, SysUser> users = sysUserMapper.selectList(null).stream()
                .collect(Collectors.toMap(SysUser::getUsername, Function.identity(), (a, b) -> a));
        SysUser employee = users.get("employee");
        SysUser agent = users.get("agent");
        if (employee == null || agent == null) {
            log.warn("缺少 employee / agent 账号，跳过演示工单初始化");
            return;
        }

        List<Seed> seeds = List.of(
                new Seed(6, "家里 VPN 连不上，提示认证失败",
                        "晚上在家办公，VPN 客户端一直提示认证失败，重装后仍无法连接，影响访问内网 OA。",
                        "NETWORK", "HIGH", "RESOLVED", employee.getId(), agent.getId()),
                new Seed(5, "企业邮箱收不到外部邮件",
                        "从昨天下午开始收不到客户发来的邮件，内部同事互发正常，已检查垃圾箱。",
                        "SOFTWARE", "MEDIUM", "RESOLVED", employee.getId(), agent.getId()),
                new Seed(4, "五楼公共打印机频繁卡纸",
                        "SH-5F-HP01 打印 A4 合同时连续卡纸，面板提示 E-05，已尝试取出残纸。",
                        "HARDWARE", "LOW", "CLOSED", employee.getId(), agent.getId()),
                new Seed(4, "域账号被锁定无法登录电脑",
                        "早上开机提示账号已被锁定，昨天修改过密码，怀疑其他系统仍在用旧密码。",
                        "ACCOUNT", "HIGH", "RESOLVED", employee.getId(), agent.getId()),
                new Seed(3, "电脑运行中蓝屏并自动重启",
                        "近两天出现三次蓝屏，错误码 IRQL_NOT_LESS_OR_EQUAL，重启后能进入系统。",
                        "HARDWARE", "URGENT", "RESOLVED", employee.getId(), agent.getId()),
                new Seed(2, "部门共享盘打开文件很慢",
                        "访问 \\\\fileserver\\dept 下的 Excel 需要等待十几秒，其他部门反馈正常。",
                        "NETWORK", "MEDIUM", "CLOSED", employee.getId(), agent.getId()),
                new Seed(2, "Office 提示产品未激活",
                        "Word 和 Excel 打开后提示产品未激活，无法编辑文档，之前一直正常。",
                        "SOFTWARE", "MEDIUM", "RESOLVED", employee.getId(), agent.getId()),
                new Seed(1, "新同事入职账号开通",
                        "新同事下周一入职，需要开通域账号、企业邮箱与 OA 权限，工号 E2026113。",
                        "ACCOUNT", "LOW", "IN_PROGRESS", employee.getId(), agent.getId()),
                new Seed(0, "会议室投屏没有信号",
                        "3 号会议室 HDMI 投屏后大屏无信号，换了一根线仍然黑屏，下午有客户拜访。",
                        "HARDWARE", "MEDIUM", "PENDING", employee.getId(), null),
                new Seed(0, "VPN 连接成功但打不开内网系统",
                        "VPN 显示已连接，浏览器访问内网门户一直转圈，其他同事正常。",
                        "NETWORK", "HIGH", "PENDING", employee.getId(), null)
        );

        Map<LocalDate, Integer> seqByDay = new HashMap<>();
        int created = 0;
        for (Seed seed : seeds) {
            LocalDate day = LocalDate.now().minusDays(seed.daysAgo());
            int seq = seqByDay.merge(day, 1, Integer::sum);
            LocalDateTime createTime = day.atTime(9, 0).plusMinutes(seq * 37L);

            Ticket ticket = new Ticket();
            ticket.setTicketNo("TK" + day.format(DAY) + String.format("%04d", seq));
            ticket.setTitle(seed.title());
            ticket.setContent(seed.content());
            ticket.setCategory(seed.category());
            ticket.setPriority(seed.priority());
            ticket.setStatus(seed.status());
            ticket.setCreatorId(seed.creatorId());
            ticket.setAssigneeId(seed.assigneeId());
            ticket.setCreateTime(createTime);
            if ("RESOLVED".equals(seed.status()) || "CLOSED".equals(seed.status())) {
                ticket.setResolveTime(createTime.plusHours(3));
            }
            ticketMapper.insert(ticket);
            created++;
        }
        log.info("演示工单初始化完成，共 {} 条，分布在前 7 天", created);
    }

    private record Seed(int daysAgo, String title, String content, String category, String priority,
                        String status, Long creatorId, Long assigneeId) {
    }
}
