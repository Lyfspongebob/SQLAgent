package com.example.sqlagent.attachment;

import com.example.sqlagent.chat.ChatSession;
import com.example.sqlagent.user.User;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

import java.time.LocalDateTime;

@Data
@Entity
@Table(
        name = "document_chunks",
        indexes = {
                @Index(
                        name = "idx_chunk_user_session",
                        columnList = "user_id,session_id"
                ),
                @Index(
                        name = "idx_chunk_attachment",
                        columnList = "attachment_id"
                )
        }
)
public class DocumentChunk {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "user_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_document_chunks_user")
    )
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "session_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_document_chunks_session")
    )
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private ChatSession session;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "attachment_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_document_chunks_attachment")
    )
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private ChatAttachment attachment;

    @Column(nullable = false, length = 512)
    private String locator;

    @Column(length = 80)
    private String type;

    @Column(length = 500)
    private String title;

    @Column(nullable = false, columnDefinition = "LONGTEXT")
    private String content;

    @Column(name = "metadata_json", columnDefinition = "TEXT")
    private String metadataJson;

    @Column(name = "char_count", nullable = false)
    private int charCount;

    @Column(name = "create_time", nullable = false)
    private LocalDateTime createTime = LocalDateTime.now();

    @Transient
    public Long getUserId() {
        return user == null ? null : user.getUserId();
    }

    public void setUserId(Long userId) {
        if (userId == null) {
            user = null;
            return;
        }
        User reference = new User();
        reference.setUserId(userId);
        user = reference;
    }

    @Transient
    public Long getSessionId() {
        return session == null ? null : session.getId();
    }

    public void setSessionId(Long sessionId) {
        if (sessionId == null) {
            session = null;
            return;
        }
        ChatSession reference = new ChatSession();
        reference.setId(sessionId);
        session = reference;
    }

    @Transient
    public Long getAttachmentId() {
        return attachment == null ? null : attachment.getId();
    }

    public void setAttachmentId(Long attachmentId) {
        if (attachmentId == null) {
            attachment = null;
            return;
        }
        ChatAttachment reference = new ChatAttachment();
        reference.setId(attachmentId);
        attachment = reference;
    }
}
