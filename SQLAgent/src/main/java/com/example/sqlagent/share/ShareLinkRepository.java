package com.example.sqlagent.share;

import org.springframework.data.repository.CrudRepository;

import java.util.List;
import java.util.Optional;

public interface ShareLinkRepository extends CrudRepository<ShareLink, Long> {
    List<ShareLink> findByUserIdOrderByCreateTimeDesc(Long userId);
    List<ShareLink> findByUserIdAndSessionId(Long userId, Long sessionId);
    Optional<ShareLink> findByToken(String token);
}
