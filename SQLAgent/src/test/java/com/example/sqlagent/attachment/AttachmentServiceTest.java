package com.example.sqlagent.attachment;

import com.example.sqlagent.chat.ChatSession;
import com.example.sqlagent.chat.ChatSessionRepository;
import com.example.sqlagent.attachment.document.DocumentArtifactCodec;
import com.example.sqlagent.attachment.document.DocumentParsingService;
import com.example.sqlagent.error.ConflictException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mock;

@ExtendWith(MockitoExtension.class)
class AttachmentServiceTest {

    @Mock
    private ChatSessionRepository sessionRepository;

    @Mock
    private ChatAttachmentRepository attachmentRepository;

    private InMemoryAttachmentStorage storage;
    private AttachmentService service;
    @BeforeEach
    void setUp() {
        AttachmentProperties properties = new AttachmentProperties();
        properties.setMaxTotalSizeBytes(1_000_000);
        properties.setMaxTotalImageBytes(1_000_000);
        properties.setMaxTotalTextChars(10_000);

        storage = new InMemoryAttachmentStorage();
        service = new AttachmentService(
                sessionRepository,
                attachmentRepository,
                storage,
                properties,
                mock(DocumentParsingService.class),
                mock(DocumentArtifactCodec.class),
                mock(DocumentIndexService.class)
        );

        ChatSession session = new ChatSession();
        session.setId(20L);
        session.setUserId(7L);
        when(sessionRepository.findById(20L)).thenReturn(Optional.of(session));
    }

    @Test
    void loadsOwnedImageAndTextAttachmentsInRequestedOrder() {
        ChatAttachment image = attachment(
                1L,
                "schema.png",
                "image/png",
                AttachmentKind.IMAGE,
                null
        );
        ChatAttachment text = attachment(
                2L,
                "rules.md",
                "text/markdown",
                AttachmentKind.TEXT,
                "只查询本学期课程"
        );

        byte[] imageBytes = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47};
        byte[] textBytes = text.getExtractedText().getBytes(StandardCharsets.UTF_8);
        storage.write(image.getStorageKey(), imageBytes);
        storage.write(text.getStorageKey(), textBytes);
        image.setSizeBytes(imageBytes.length);
        text.setSizeBytes(textBytes.length);

        when(attachmentRepository.findByUserIdAndIdInOrderByIdAsc(
                eq(7L),
                any()
        )).thenReturn(List.of(image, text));

        AttachmentService.LoadedAttachments loaded =
                service.loadForAgentMessage(7L, 20L, List.of(2L, 1L));

        assertEquals(2, loaded.payloads().size());
        assertEquals("rules.md", loaded.payloads().get(0).name());
        assertEquals("只查询本学期课程", loaded.payloads().get(0).textContent());
        assertEquals("schema.png", loaded.payloads().get(1).name());
        assertTrue(loaded.payloads().get(1).isImage());
        assertArrayEquals(imageBytes, loaded.payloads().get(1).bytes());
    }

    @Test
    void rejectsAttachmentAlreadyBoundToMessage() {
        ChatAttachment attachment = attachment(
                3L,
                "used.csv",
                "text/csv",
                AttachmentKind.TEXT,
                "id,name\n1,Alice"
        );
        attachment.setMessageId(99L);

        when(attachmentRepository.findByUserIdAndIdInOrderByIdAsc(
                eq(7L),
                any()
        )).thenReturn(List.of(attachment));

        assertThrows(
                ConflictException.class,
                () -> service.loadForAgentMessage(7L, 20L, List.of(3L))
        );
    }

    private ChatAttachment attachment(
            Long id,
            String name,
            String contentType,
            AttachmentKind kind,
            String text
    ) {
        ChatAttachment attachment = new ChatAttachment();
        attachment.setId(id);
        attachment.setUserId(7L);
        attachment.setSessionId(20L);
        attachment.setOriginalName(name);
        attachment.setStorageKey("test/" + id);
        attachment.setContentType(contentType);
        attachment.setKind(kind);
        attachment.setExtractedText(text);
        attachment.setSizeBytes(1);
        return attachment;
    }

    private static class InMemoryAttachmentStorage implements AttachmentStorage {
        private final Map<String, byte[]> files = new HashMap<>();

        @Override
        public void write(String storageKey, byte[] content) {
            files.put(storageKey, content.clone());
        }

        @Override
        public byte[] read(String storageKey) {
            return files.get(storageKey).clone();
        }

        @Override
        public void delete(String storageKey) {
            files.remove(storageKey);
        }
    }
}
