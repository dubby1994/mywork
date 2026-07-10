package com.mywork.agent.storage.model;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 待办事项
 */
public class TodoItem {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private int id;
    private String content;            // 待办内容
    private String sourceActivityId;   // 来源截图记录ID
    private LocalDateTime discoveredAt;// 发现时间
    private String status;             // PENDING / DONE / IGNORED
    private String priority;           // HIGH / MEDIUM / LOW
    private String source;             // 来源描述（如：截图任务管理器 / 推断）

    public TodoItem() {}

    public static TodoItem pending(String content, String sourceActivityId,
                                   LocalDateTime discoveredAt, String priority, String source) {
        TodoItem t = new TodoItem();
        t.content = content;
        t.sourceActivityId = sourceActivityId;
        t.discoveredAt = discoveredAt;
        t.status = "PENDING";
        t.priority = priority == null ? "MEDIUM" : priority;
        t.source = source == null ? "截图" : source;
        return t;
    }

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }

    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }

    public String getSourceActivityId() { return sourceActivityId; }
    public void setSourceActivityId(String sourceActivityId) { this.sourceActivityId = sourceActivityId; }

    public LocalDateTime getDiscoveredAt() { return discoveredAt; }
    public void setDiscoveredAt(LocalDateTime discoveredAt) { this.discoveredAt = discoveredAt; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getPriority() { return priority; }
    public void setPriority(String priority) { this.priority = priority; }

    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }

    public boolean isPending() { return "PENDING".equalsIgnoreCase(status); }

    @Override
    public String toString() {
        return String.format("[%s] %s (%s, %s) @ %s",
                status, content, priority, source,
                discoveredAt == null ? "?" : discoveredAt.format(FMT));
    }
}
