package com.zyh.kbqa.security;

import com.zyh.kbqa.common.BizException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * 从安全上下文中取当前登录用户 ID（JWT 的 subject）。只能在请求线程中调用。
 */
public final class CurrentUser {

    private CurrentUser() {
    }

    public static Long id() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth.getName() == null) {
            throw new BizException(HttpStatus.UNAUTHORIZED, "未登录");
        }
        return Long.valueOf(auth.getName());
    }
}
