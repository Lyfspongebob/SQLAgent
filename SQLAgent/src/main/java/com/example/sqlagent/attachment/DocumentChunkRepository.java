package com.example.sqlagent.attachment;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface DocumentChunkRepository
        extends JpaRepository<DocumentChunk, Long> {

    @Query("""
            select chunk
            from DocumentChunk chunk
            where chunk.user.userId = :userId
              and chunk.session.id = :sessionId
            order by chunk.attachment.id asc, chunk.id asc
            """)
    List<DocumentChunk> findByUserIdAndSessionIdOrderByAttachmentIdAscIdAsc(
            @Param("userId") Long userId,
            @Param("sessionId") Long sessionId
    );

    @Query("""
            select chunk
            from DocumentChunk chunk
            where chunk.user.userId = :userId
              and chunk.attachment.id = :attachmentId
            order by chunk.id asc
            """)
    List<DocumentChunk> findByUserIdAndAttachmentIdOrderByIdAsc(
            @Param("userId") Long userId,
            @Param("attachmentId") Long attachmentId
    );

    @Query("""
            select chunk
            from DocumentChunk chunk
            where chunk.user.userId = :userId
              and chunk.session.id = :sessionId
              and chunk.id in :ids
            """)
    List<DocumentChunk> findByUserIdAndSessionIdAndIdIn(
            @Param("userId") Long userId,
            @Param("sessionId") Long sessionId,
            @Param("ids") List<Long> ids
    );

    @Modifying
    @Query("""
            delete from DocumentChunk chunk
            where chunk.user.userId = :userId
              and chunk.attachment.id = :attachmentId
            """)
    void deleteByUserIdAndAttachmentId(
            @Param("userId") Long userId,
            @Param("attachmentId") Long attachmentId
    );

    @Modifying
    @Query("""
            delete from DocumentChunk chunk
            where chunk.user.userId = :userId
              and chunk.session.id = :sessionId
            """)
    void deleteByUserIdAndSessionId(
            @Param("userId") Long userId,
            @Param("sessionId") Long sessionId
    );
}
