package com.itops.agent.support;

import cn.dev33.satoken.stp.StpUtil;
import com.itops.agent.common.BusinessException;
import com.itops.agent.entity.SysUser;
import com.itops.agent.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 获取当前登录用户，并判断是否属于运维侧（管理员 / 运维）。
 */
@Component
@RequiredArgsConstructor
public class CurrentUser {

    public static final String ROLE_ADMIN = "ADMIN";
    public static final String ROLE_AGENT = "AGENT";
    public static final String ROLE_EMPLOYEE = "EMPLOYEE";

    private final SysUserMapper sysUserMapper;

    public SysUser get() {
        long id = StpUtil.getLoginIdAsLong();
        SysUser user = sysUserMapper.selectById(id);
        if (user == null || Integer.valueOf(0).equals(user.getStatus())) {
            throw new BusinessException(401, "账号不存在或已被禁用");
        }
        return user;
    }

    public boolean isStaff() {
        String role = get().getRole();
        return ROLE_ADMIN.equals(role) || ROLE_AGENT.equals(role);
    }

    public boolean isAdmin() {
        return ROLE_ADMIN.equals(get().getRole());
    }
}
