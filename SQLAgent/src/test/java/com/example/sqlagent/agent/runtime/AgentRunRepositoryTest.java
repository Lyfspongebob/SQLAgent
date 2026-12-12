package com.example.sqlagent.agent.runtime;

import com.example.sqlagent.chat.ChatSession;
import com.example.sqlagent.chat.ChatSessionRepository;
import com.example.sqlagent.user.User;
import com.example.sqlagent.user.UserRepository;
import com.example.sqlagent.user.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles("test")
@SpringBootTest
class AgentRunRepositoryTest {

    @Autowired
    private AgentRunRepository runRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ChatSessionRepository sessionRepository;

    @Test
    void findsOnlyLatestRunWhenSessionHasMultipleRuns() {
        User user = new User();
        user.setUsername("run_repo_" + System.nanoTime());
        user.setPassword("test-password");
        user.setRole(UserRole.USER);
        user = userRepository.save(user);

        ChatSession session = new ChatSession();
        session.setUser(user);
        session.setTitle("Run 查询测试");
        session = sessionRepository.save(session);

        LocalDateTime now = LocalDateTime.now();
        AgentRun older = run(user, session, "older-run", now.minusMinutes(2));
        AgentRun latest = run(user, session, "latest-run", now.minusMinutes(1));
        runRepository.save(older);
        runRepository.save(latest);

        AgentRun found = runRepository
                .findRecentRuns(
                        user.getUserId(),
                        session.getId(),
                        PageRequest.of(0, 1)
                )
                .stream()
                .findFirst()
                .orElseThrow();

        assertThat(found.getId()).isEqualTo(latest.getId());
    }

    private AgentRun run(
            User user,
            ChatSession session,
            String id,
            LocalDateTime startedAt
    ) {
        AgentRun run = new AgentRun();
        run.setId(id);
        run.setUser(user);
        run.setSession(session);
        run.setStartedAt(startedAt);
        run.setModel("test-model");
        return run;
    }
}
