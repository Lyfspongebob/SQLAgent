package com.example.sqlagent.user;

import com.example.sqlagent.chat.ChatSession;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
@Entity
@Table(name = "sql_agent_users")
public class User implements Serializable {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "user_id")
    private Long userId;

    @Column(unique = true, nullable = false)
    private String username;

    @JsonIgnore
    @Column(nullable = false)
    private String password;

    private String nickname;

    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @Column(
            name = "user_role",
            nullable = false,
            length = 20,
            columnDefinition = "varchar(20) default 'USER'"
    )
    private UserRole role = UserRole.USER;

    @Column(name = "create_time")
    private LocalDateTime createTime = LocalDateTime.now();

    @OneToMany(mappedBy = "user", fetch = FetchType.LAZY)
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private List<ChatSession> sessions = new ArrayList<>();

    @PrePersist
    private void applyDefaultRole() {
        if (role == null) {
            role = UserRole.USER;
        }
    }
}
