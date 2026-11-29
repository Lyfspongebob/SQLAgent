package com.example.sqlagent.user;

import cn.dev33.satoken.stp.StpUtil;
import com.example.sqlagent.dto.LoginRequest;
import com.example.sqlagent.dto.LoginResponse;
import com.example.sqlagent.dto.RegisterRequest;
import com.example.sqlagent.dto.UpdateProfileRequest;
import com.example.sqlagent.error.AuthenticationException;
import com.example.sqlagent.error.ConflictException;
import com.example.sqlagent.error.ErrorCode;
import com.example.sqlagent.error.ForbiddenException;
import com.example.sqlagent.error.NotFoundException;
import com.example.sqlagent.error.ValidationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.Optional;
import java.util.Objects;

@Service
public class UserService {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Value("${admin.registration-key:}")
    private String adminRegistrationKey;

    @Transactional
    public User register(RegisterRequest request) {
        if (userRepository.existsByUsername(request.getUsername())) {
            throw new ConflictException(
                    ErrorCode.USERNAME_ALREADY_EXISTS,
                    "用户名已存在"
            );
        }

        UserRole role = resolveRegistrationRole(request);

        User user = new User();
        user.setUsername(request.getUsername());
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setNickname(request.getNickname() != null ? request.getNickname() : request.getUsername());
        user.setRole(role);
        return userRepository.save(user);
    }

    public LoginResponse login(LoginRequest request) {
        Optional<User> userOpt = userRepository.findByUsername(request.getUsername());
        if (userOpt.isEmpty()) {
            throw new AuthenticationException(
                    ErrorCode.INVALID_CREDENTIALS,
                    "用户名或密码错误"
            );
        }

        User user = userOpt.get();
        if (!passwordEncoder.matches(request.getPassword(), user.getPassword())) {
            throw new AuthenticationException(
                    ErrorCode.INVALID_CREDENTIALS,
                    "用户名或密码错误"
            );
        }

        StpUtil.login(user.getUserId());
        String token = StpUtil.getTokenValue();

        return new LoginResponse(token, user);
    }

    @Transactional
    public void logout() {
        long userId = StpUtil.getLoginIdAsLong();
        StpUtil.logout();
    }

    public User getUserById(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new NotFoundException(
                        ErrorCode.USER_NOT_FOUND,
                        "用户不存在"
                ));
    }

    @Transactional
    public User updateCurrentUser(UpdateProfileRequest request) {
        long userId = StpUtil.getLoginIdAsLong();
        User user = getUserById(userId);
        String username = request.getUsername().trim();
        if (username.length() < 3 || username.length() > 50) {
            throw new ValidationException(
                    ErrorCode.REQUEST_VALIDATION_FAILED,
                    "用户名长度必须在 3 到 50 位之间"
            );
        }
        if (!Objects.equals(username, user.getUsername())) {
            userRepository.findByUsername(username)
                    .filter(existing -> !Objects.equals(
                            existing.getUserId(),
                            userId
                    ))
                    .ifPresent(existing -> {
                        throw new ConflictException(
                                ErrorCode.USERNAME_ALREADY_EXISTS,
                                "用户名已存在"
                        );
                    });
            user.setUsername(username);
        }

        String nickname = request.getNickname() == null
                ? ""
                : request.getNickname().trim();
        user.setNickname(nickname.isEmpty() ? username : nickname);
        return userRepository.save(user);
    }

    private UserRole resolveRegistrationRole(RegisterRequest request) {
        String accountType = request.getAccountType() == null
                ? "USER"
                : request.getAccountType().trim().toUpperCase(Locale.ROOT);
        if (accountType.isEmpty()) {
            accountType = "USER";
        }

        if ("USER".equals(accountType)) {
            return UserRole.USER;
        }
        if (!"ADMIN".equals(accountType)) {
            throw new ValidationException(
                    ErrorCode.REQUEST_VALIDATION_FAILED,
                    "账号类型不合法"
            );
        }

        verifyAdminRegistrationKey(request.getAdminRegistrationKey());
        return UserRole.ADMIN;
    }

    private void verifyAdminRegistrationKey(String submittedKey) {
        String configuredKey = adminRegistrationKey == null
                ? ""
                : adminRegistrationKey.trim();
        String candidateKey = submittedKey == null
                ? ""
                : submittedKey.trim();
        boolean matches = !configuredKey.isBlank()
                && !candidateKey.isBlank()
                && MessageDigest.isEqual(
                        configuredKey.getBytes(StandardCharsets.UTF_8),
                        candidateKey.getBytes(StandardCharsets.UTF_8)
                );
        if (!matches) {
            throw new ForbiddenException(
                    ErrorCode.ADMIN_REGISTRATION_DENIED,
                    "管理员注册凭证无效"
            );
        }
    }
}
