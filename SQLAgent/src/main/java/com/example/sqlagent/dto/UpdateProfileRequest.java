package com.example.sqlagent.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class UpdateProfileRequest {
    @NotBlank(message = "用户名不能为空")
    @Size(min = 3, max = 50, message = "用户名长度必须在 3 到 50 位之间")
    private String username;

    @Size(max = 50, message = "昵称不能超过 50 位")
    private String nickname;
}
