package com.example.sqlagent.chat;

import org.springframework.data.repository.CrudRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ChatMessageRepository extends CrudRepository<ChatMessage, Long> {
    @Query("""
            select message
            from ChatMessage message
            where message.user.userId = :userId
              and message.session.id = :sessionId
            order by message.createTime asc
            """)
    List<ChatMessage> findByUserIdAndSessionIdOrderByCreateTimeAsc(
            @Param("userId") Long userId,
            @Param("sessionId") Long sessionId
    );

    @Query("""
            select message
            from ChatMessage message
            where message.user.userId = :userId
            order by message.createTime desc
            """)
    List<ChatMessage> findByUserIdOrderByCreateTimeDesc(
            @Param("userId") Long userId
    );

    @Query("select count(m) from ChatMessage m where m.user.userId=:userId and m.session.id=:sessionId")
    long countInSession(@Param("userId") Long userId, @Param("sessionId") Long sessionId);

    @Modifying(flushAutomatically = true)
    @Query("""
            delete from ChatMessage message
            where message.user.userId = :userId
              and message.session.id = :sessionId
            """)
    void deleteByUserIdAndSessionId(
            @Param("userId") Long userId,
            @Param("sessionId") Long sessionId
    );
}
