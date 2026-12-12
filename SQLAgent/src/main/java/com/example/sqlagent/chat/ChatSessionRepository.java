package com.example.sqlagent.chat;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface ChatSessionRepository extends CrudRepository<ChatSession, Long> {
    @Query("""
            select session
            from ChatSession session
            where session.user.userId = :userId
            order by session.pinned desc, session.updateTime desc
            """)
    List<ChatSession> findByUserIdOrderByPinnedDescUpdateTimeDesc(
            @Param("userId") Long userId
    );

    @Query("""
            select session
            from ChatSession session
            where (
                    session.updateTime < :cutoff
                    or (
                        session.updateTime is null
                        and session.createTime < :cutoff
                    )
            )
            order by session.updateTime asc, session.id asc
            """)
    List<ChatSession> findExpiredSessions(
            @Param("cutoff") LocalDateTime cutoff,
            Pageable pageable
    );

    @Modifying(flushAutomatically = true)
    @Query("""
            delete from ChatSession session
            where session.user.userId = :userId
              and session.id = :id
            """)
    void deleteByUserIdAndId(
            @Param("userId") Long userId,
            @Param("id") Long id
    );
}
