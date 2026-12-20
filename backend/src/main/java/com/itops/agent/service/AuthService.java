package com.itops.agent.service;

import cn.dev33.satoken.secure.BCrypt;
import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.itops.agent.common.BusinessException;
import com.itops.agent.dto.LoginDTO;
import com.itops.agent.entity.SysUser;
import com.itops.agent.mapper.SysUserMapper;
import com.itops.agent.support.CurrentUser;
import com.itops.agent.vo.LoginVO;
import com.itops.agent.vo.UserVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 登录鉴权：校验账号密码后签发 JWT。
 */
@Service
@RequiredArgsConstructor
public class AuthService {

    private final SysUserMapper sysUserMapper;
    private final CurrentUser currentUser;

    public LoginVO login(LoginDTO dto) {
        SysUser user = sysUserMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getUsername, dto.getUsername().trim()));
        if (user == null || !BCrypt.checkpw(dto.getPassword(), user.getPassword())) {
            throw new BusinessException("用户名或密码错误");
        }
        if (Integer.valueOf(0).equals(user.getStatus())) {
            throw new BusinessException(403, "账号已被禁用，请联系管理员");
        }
        StpUtil.login(user.getId());
        return new LoginVO(StpUtil.getTokenValue(), toUserVO(user));
    }

    public UserVO me() {
        return toUserVO(currentUser.get());
    }

    public void logout() {
        StpUtil.logout();
    }

    public static UserVO toUserVO(SysUser user) {
        return new UserVO(user.getId(), user.getUsername(), user.getRealName(), user.getRole());
    }
}
