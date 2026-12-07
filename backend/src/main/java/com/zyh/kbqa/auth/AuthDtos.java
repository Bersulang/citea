package com.zyh.kbqa.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class AuthDtos {

    private AuthDtos() {
    }

    public record RegisterReq(
            @NotBlank(message = "用户名不能为空")
            @Pattern(regexp = "^[A-Za-z0-9_]{3,50}$", message = "用户名为 3-50 位字母、数字或下划线")
            String username,
            @NotBlank(message = "密码不能为空")
            @Size(min = 6, max = 64, message = "密码长度为 6-64 位")
            String password,
            @Size(max = 50, message = "昵称不能超过 50 个字")
            String nickname) {
    }

    public record LoginReq(
            @NotBlank(message = "用户名不能为空") String username,
            @NotBlank(message = "密码不能为空") String password) {
    }

    public record UserVO(Long id, String username, String nickname) {
        static UserVO of(SysUser u) {
            return new UserVO(u.getId(), u.getUsername(), u.getNickname());
        }
    }

    public record LoginResp(String token, UserVO user) {
    }

    public record UpdateProfileReq(
            @NotBlank(message = "昵称不能为空")
            @Size(max = 50, message = "昵称不能超过 50 个字")
            String nickname) {
    }

    public record ChangePasswordReq(
            @NotBlank(message = "请输入当前密码")
            String currentPassword,
            @NotBlank(message = "请输入新密码")
            @Size(min = 6, max = 64, message = "新密码长度为 6-64 位")
            String newPassword) {
    }
}
