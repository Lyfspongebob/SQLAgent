package com.example.sqlagent.share;

import org.springframework.data.repository.CrudRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ShareLinkRepository extends CrudRepository<ShareLink, Long> {
    @Query("""
            select link
            from ShareLink link
            where link.user.userId = :userId
            order by link.createTime desc
            """)
    List<ShareLink> findByUserIdOrderByCreateTimeDesc(
            @Param("userId") Long userId
    );

    @Query("""
            select link
            from ShareLink link
            where link.user.userId = :userId
              and link.session.id = :sessionId
            """)
    List<ShareLink> findByUserIdAndSessionId(
            @Param("userId") Long userId,
            @Param("sessionId") Long sessionId
    );

    Optional<ShareLink> findByToken(String token);
}
