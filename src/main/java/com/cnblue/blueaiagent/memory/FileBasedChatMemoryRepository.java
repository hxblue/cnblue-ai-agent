package com.cnblue.blueaiagent.memory;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.chat.memory.ChatMemoryRepository;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class FileBasedChatMemoryRepository implements ChatMemoryRepository {

    private final Path baseDir;

    private final ObjectMapper objectMapper = new ObjectMapper();

    public FileBasedChatMemoryRepository(String dir) {
        this.baseDir = Path.of(dir);
        try {
            Files.createDirectories(this.baseDir);
        } catch (IOException e) {
            throw new RuntimeException("创建聊天记忆目录失败：" + dir, e);
        }
    }

    @Override
    public List<String> findConversationIds() {
        try {
            if (!Files.exists(baseDir)) {
                return List.of();
            }

            try (var stream = Files.list(baseDir)) {
                return stream
                        .filter(path -> path.toString().endsWith(".json"))
                        .map(path -> path.getFileName().toString())
                        .map(fileName -> fileName.substring(0, fileName.length() - ".json".length()))
                        .toList();
            }
        } catch (IOException e) {
            throw new RuntimeException("读取会话 ID 失败", e);
        }
    }

    @Override
    public List<Message> findByConversationId(String conversationId) {
        Path file = getConversationFile(conversationId);

        if (!Files.exists(file)) {
            return List.of();
        }

        try {
            List<MessageDto> dtoList = objectMapper.readValue(
                    Files.readString(file),
                    new TypeReference<List<MessageDto>>() {
                    }
            );

            List<Message> messages = new ArrayList<>();

            for (MessageDto dto : dtoList) {
                messages.add(toMessage(dto));
            }

            return messages;
        } catch (IOException e) {
            throw new RuntimeException("读取聊天记忆失败，conversationId = " + conversationId, e);
        }
    }

    @Override
    public void saveAll(String conversationId, List<Message> messages) {
        Path file = getConversationFile(conversationId);

        try {
            List<MessageDto> dtoList = messages.stream()
                    .map(this::toDto)
                    .toList();

            String json = objectMapper.writerWithDefaultPrettyPrinter()
                    .writeValueAsString(dtoList);

            Files.writeString(file, json);
        } catch (IOException e) {
            throw new RuntimeException("保存聊天记忆失败，conversationId = " + conversationId, e);
        }
    }

    @Override
    public void deleteByConversationId(String conversationId) {
        Path file = getConversationFile(conversationId);

        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            throw new RuntimeException("删除聊天记忆失败，conversationId = " + conversationId, e);
        }
    }

    private Path getConversationFile(String conversationId) {
        String safeFileName = conversationId.replaceAll("[^a-zA-Z0-9-_]", "_");
        return baseDir.resolve(safeFileName + ".json");
    }

    private MessageDto toDto(Message message) {
        return new MessageDto(
                message.getMessageType().name(),
                message.getText()
        );
    }

    private Message toMessage(MessageDto dto) {
        MessageType type = MessageType.valueOf(dto.type());

        return switch (type) {
            case USER -> new UserMessage(dto.text());
            case ASSISTANT -> new AssistantMessage(dto.text());
            case SYSTEM -> new SystemMessage(dto.text());
            default -> new UserMessage(dto.text());
        };
    }

    private record MessageDto(String type, String text) {
    }
}