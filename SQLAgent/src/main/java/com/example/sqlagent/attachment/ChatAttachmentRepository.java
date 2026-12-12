package com.example.sqlagent.attachment;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface ChatAttachmentRepository extends JpaRepository<ChatAttachment, Long> {
    @Query("""
            select attachment
            from ChatAttachment attachment
            where attachment.user.userId = :userId
              and attachment.id in :ids
            order by attachment.id asc
            """)
    List<ChatAttachment> findByUserIdAndIdInOrderByIdAsc(
            @Param("userId") Long userId,
            @Param("ids") Collection<Long> ids
    );

    @Query("""
            select attachment
            from ChatAttachment attachment
            where attachment.user.userId = :userId
              and attachment.message.id in :messageIds
            """)
    List<ChatAttachment> findByUserIdAndMessageIdIn(
            @Param("userId") Long userId,
            @Param("messageIds") Collection<Long> messageIds
    );

    @Query("""
            select attachment
            from ChatAttachment attachment
            where attachment.user.userId = :userId
              and attachment.session.id = :sessionId
            order by attachment.id asc
            """)
    List<ChatAttachment> findByUserIdAndSessionIdOrderByIdAsc(
            @Param("userId") Long userId,
            @Param("sessionId") Long sessionId
    );

    @Query("""
            select count(attachment)
            from ChatAttachment attachment
            where attachment.user.userId = :userId
              and attachment.session.id = :sessionId
              and attachment.message is null
            """)
    long countByUserIdAndSessionIdAndMessageIdIsNull(
            @Param("userId") Long userId,
            @Param("sessionId") Long sessionId
    );

    @Modifying(flushAutomatically = true)
    @Query("""
            delete from ChatAttachment attachment
            where attachment.user.userId = :userId
              and attachment.session.id = :sessionId
            """)
    void deleteByUserIdAndSessionId(
            @Param("userId") Long userId,
            @Param("sessionId") Long sessionId
    );
}
