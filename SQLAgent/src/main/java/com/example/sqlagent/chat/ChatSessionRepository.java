package com.example.sqlagent.chat;

import org.springframework.data.domain.Pageable;
import org.springframework.transaction.annotation.Transactional;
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

    // Update only the requested metadata, never merge a stale knowledge preference from an in-flight turn.
    @Transactional @Modifying
    @Query("update ChatSession s set s.title=:title, s.updateTime=:time where s.user.userId=:uid and s.id=:sid")
    int title(@Param("uid") long uid, @Param("sid") long sid, @Param("title") String title, @Param("time") LocalDateTime time);

    @Transactional @Modifying
    @Query("update ChatSession s set s.updateTime=:time where s.user.userId=:uid and s.id=:sid")
    int touch(@Param("uid") long uid, @Param("sid") long sid, @Param("time") LocalDateTime time);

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
