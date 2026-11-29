package com.example.sqlagent.agent.context;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 上下文 token 的近似估算器。
 *
 * <p>估算用于“发送前预算控制”，API 返回的真实 usage 用于事后审计。
 * 中文按接近 1 字 1 token、ASCII 按约 4 字符 1 token 处理，图片按配置固定预算，
 * 不扫描 Base64 内容。</p>
 */
@Component
public class AgentTokenEstimator {
    private final AgentContextProperties properties;

    public AgentTokenEstimator(AgentContextProperties properties) {
        this.properties = properties;
    }

    public int estimateMessages(List<Map<String, Object>> messages) {
        return estimateValue(messages) + 16;
    }

    public int estimateTools(List<Map<String, Object>> tools) {
        return tools == null || tools.isEmpty()
                ? 0
                : estimateValue(tools) + 16;
    }

    public int estimateValue(Object value) {
        if (value == null) {
            return 0;
        }
        if (value instanceof String text) {
            return estimateText(text);
        }
        if (value instanceof Map<?, ?> map) {
            // 多模态图片的真实视觉 token 由模型供应商决定；这里用一个保守可配置值，
            // 避免把数 MB Base64 误算成数万 token。
            if (map.containsKey("image_url")) {
                return properties.getImageTokenEstimate();
            }
            int total = 0;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                total += estimateText(String.valueOf(entry.getKey()));
                total += estimateValue(entry.getValue());
            }
            return total;
        }
        if (value instanceof Iterable<?> iterable) {
            int total = 0;
            for (Object item : iterable) {
                total += estimateValue(item);
            }
            return total;
        }
        if (value.getClass().isArray()) {
            int total = 0;
            int length = java.lang.reflect.Array.getLength(value);
            for (int index = 0; index < length; index++) {
                total += estimateValue(
                        java.lang.reflect.Array.get(value, index)
                );
            }
            return total;
        }
        return estimateText(String.valueOf(value));
    }

    public int estimateText(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        if (text.startsWith("data:image/")) {
            return properties.getImageTokenEstimate();
        }

        double tokens = 0;
        int asciiRun = 0;
        for (int offset = 0; offset < text.length(); ) {
            int codePoint = text.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (codePoint <= 0x7F) {
                if (isAsciiTokenCharacter(codePoint)) {
                    asciiRun++;
                    continue;
                }
                tokens += asciiRun / 4.0;
                asciiRun = 0;
                tokens += Character.isWhitespace(codePoint) ? 0.25 : 0.5;
            } else {
                tokens += asciiRun / 4.0;
                asciiRun = 0;
                tokens += 1;
            }
        }
        tokens += asciiRun / 4.0;
        return Math.max(1, (int) Math.ceil(tokens));
    }

    public String truncateToTokens(String text, int maxTokens) {
        // 二分字符边界比逐字符重复估算更快，并尽量保留完整 Unicode code point。
        if (text == null || text.isEmpty() || maxTokens <= 0) {
            return "";
        }
        if (estimateText(text) <= maxTokens) {
            return text;
        }

        String marker = "\n[已按上下文预算截断]";
        int markerTokens = estimateText(marker);
        int contentBudget = Math.max(1, maxTokens - markerTokens);
        int low = 0;
        int high = text.length();
        while (low < high) {
            int middle = (low + high + 1) >>> 1;
            if (estimateText(text.substring(0, middle)) <= contentBudget) {
                low = middle;
            } else {
                high = middle - 1;
            }
        }
        int cut = low;
        if (cut > 0 && Character.isHighSurrogate(text.charAt(cut - 1))) {
            cut--;
        }
        return text.substring(0, Math.max(0, cut)).stripTrailing()
                + marker;
    }

    private boolean isAsciiTokenCharacter(int codePoint) {
        return Character.isLetterOrDigit(codePoint)
                || codePoint == '_'
                || codePoint == '-'
                || codePoint == '/'
                || codePoint == ':'
                || codePoint == '.';
    }
}
