package com.example.sqlagent.attachment;

import com.example.sqlagent.chat.ChatMessage;
import com.example.sqlagent.chat.ChatSession;
import com.example.sqlagent.user.User;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
@Entity
@Table(
        name = "chat_attachments",
        indexes = {
                @Index(name = "idx_attachment_user_session", columnList = "user_id,session_id"),
                @Index(name = "idx_attachment_message", columnList = "message_id")
        }
)
public class ChatAttachment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "user_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_chat_attachments_user")
    )
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "session_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_chat_attachments_session")
    )
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private ChatSession session;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "message_id",
            foreignKey = @ForeignKey(name = "fk_chat_attachments_message")
    )
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private ChatMessage message;

    @OneToMany(mappedBy = "attachment", fetch = FetchType.LAZY)
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private List<DocumentChunk> documentChunks = new ArrayList<>();

    @Column(name = "original_name", nullable = false, length = 255)
    private String originalName;

    @Column(name = "storage_key", nullable = false, unique = true, length = 512)
    private String storageKey;

    @Column(name = "content_type", nullable = false, length = 120)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private AttachmentKind kind;

    @Column(name = "extracted_text", columnDefinition = "LONGTEXT")
    private String extractedText;

    @Column(name = "manifest_json", columnDefinition = "LONGTEXT")
    private String manifestJson;

    @Column(name = "parsed_storage_key", length = 512)
    private String parsedStorageKey;

    @Column(name = "parser_version", length = 32)
    private String parserVersion;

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
    public Long getMessageId() {
        return message == null ? null : message.getId();
    }

    public void setMessageId(Long messageId) {
        if (messageId == null) {
            message = null;
            return;
        }
        ChatMessage reference = new ChatMessage();
        reference.setId(messageId);
        message = reference;
    }
}
