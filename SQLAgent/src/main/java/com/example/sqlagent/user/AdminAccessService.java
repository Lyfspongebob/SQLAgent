package com.example.sqlagent.user;

import cn.dev33.satoken.stp.StpUtil;
import com.example.sqlagent.error.ErrorCode;
import com.example.sqlagent.error.ForbiddenException;
import com.example.sqlagent.error.NotFoundException;
import org.springframework.stereotype.Service;

@Service
public class AdminAccessService {
    private final UserRepository userRepository;

    public AdminAccessService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    public User requireAdmin() {
        long userId = StpUtil.getLoginIdAsLong();
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new NotFoundException(
                        ErrorCode.USER_NOT_FOUND,
                        "用户不存在"
                ));
        if (user.getRole() != UserRole.ADMIN) {
            throw new ForbiddenException(
                    ErrorCode.ACCESS_DENIED,
                    "仅管理员可以执行此操作"
            );
        }
        return user;
    }
}
