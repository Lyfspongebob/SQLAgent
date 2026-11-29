package com.example.sqlagent.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class RegisterRequest {
    @NotBlank(message = "用户名不能为空")
    @Size(min = 3, max = 50, message = "用户名长度必须在 3 到 50 位之间")
    private String username;

    @NotBlank(message = "密码不能为空")
    @Size(min = 6, max = 128, message = "密码长度必须在 6 到 128 位之间")
    private String password;

    @Size(max = 50, message = "昵称不能超过 50 位")
    private String nickname;

    @Size(max = 20, message = "账号类型不合法")
    private String accountType;

    @Size(max = 256, message = "管理员注册密钥过长")
    private String adminRegistrationKey;
}
