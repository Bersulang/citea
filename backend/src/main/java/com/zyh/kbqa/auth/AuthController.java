package com.zyh.kbqa.auth;

import com.zyh.kbqa.auth.AuthDtos.ChangePasswordReq;
import com.zyh.kbqa.auth.AuthDtos.LoginReq;
import com.zyh.kbqa.auth.AuthDtos.LoginResp;
import com.zyh.kbqa.auth.AuthDtos.RegisterReq;
import com.zyh.kbqa.auth.AuthDtos.UpdateProfileReq;
import com.zyh.kbqa.auth.AuthDtos.UserVO;
import com.zyh.kbqa.common.ApiResult;
import com.zyh.kbqa.security.CurrentUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/register")
    public ApiResult<LoginResp> register(@Valid @RequestBody RegisterReq req) {
        return ApiResult.ok(authService.register(req));
    }

    @PostMapping("/login")
    public ApiResult<LoginResp> login(@Valid @RequestBody LoginReq req) {
        return ApiResult.ok(authService.login(req));
    }

    @GetMapping("/me")
    public ApiResult<UserVO> me() {
        return ApiResult.ok(authService.me(CurrentUser.id()));
    }

    @PatchMapping("/profile")
    public ApiResult<UserVO> updateProfile(@Valid @RequestBody UpdateProfileReq req) {
        return ApiResult.ok(authService.updateProfile(CurrentUser.id(), req));
    }

    @PutMapping("/password")
    public ApiResult<Void> changePassword(@Valid @RequestBody ChangePasswordReq req) {
        authService.changePassword(CurrentUser.id(), req);
        return ApiResult.ok();
    }
}
