package com.zyh.kbqa.auth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.zyh.kbqa.auth.AuthDtos.ChangePasswordReq;
import com.zyh.kbqa.auth.AuthDtos.LoginReq;
import com.zyh.kbqa.auth.AuthDtos.LoginResp;
import com.zyh.kbqa.auth.AuthDtos.RegisterReq;
import com.zyh.kbqa.auth.AuthDtos.UpdateProfileReq;
import com.zyh.kbqa.auth.AuthDtos.UserVO;
import com.zyh.kbqa.common.BizException;
import com.zyh.kbqa.security.TokenService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final SysUserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;

    public LoginResp register(RegisterReq req) {
        SysUser user = new SysUser();
        user.setUsername(req.username());
        user.setPasswordHash(passwordEncoder.encode(req.password()));
        user.setNickname(StringUtils.hasText(req.nickname()) ? req.nickname().trim() : req.username());
        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException e) {
            throw BizException.conflict("用户名已被注册");
        }
        return new LoginResp(tokenService.issue(user.getId(), user.getUsername()), UserVO.of(user));
    }

    public LoginResp login(LoginReq req) {
        SysUser user = userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getUsername, req.username()));
        if (user == null || !passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            throw new BizException(HttpStatus.UNAUTHORIZED, "用户名或密码错误");
        }
        return new LoginResp(tokenService.issue(user.getId(), user.getUsername()), UserVO.of(user));
    }

    public UserVO me(Long userId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(HttpStatus.UNAUTHORIZED, "用户不存在");
        }
        return UserVO.of(user);
    }

    public UserVO updateProfile(Long userId, UpdateProfileReq req) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(HttpStatus.UNAUTHORIZED, "用户不存在");
        }
        String nickname = req.nickname().trim();
        if (nickname.isEmpty()) {
            throw BizException.badRequest("昵称不能为空");
        }
        user.setNickname(nickname);
        userMapper.updateById(user);
        return UserVO.of(user);
    }

    public void changePassword(Long userId, ChangePasswordReq req) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(HttpStatus.UNAUTHORIZED, "用户不存在");
        }
        if (!passwordEncoder.matches(req.currentPassword(), user.getPasswordHash())) {
            throw BizException.badRequest("当前密码不正确");
        }
        if (passwordEncoder.matches(req.newPassword(), user.getPasswordHash())) {
            throw BizException.badRequest("新密码不能与当前密码相同");
        }
        user.setPasswordHash(passwordEncoder.encode(req.newPassword()));
        userMapper.updateById(user);
    }
}
