package com.mywork.agent.summary;

import com.mywork.agent.ai.AIService;
import com.mywork.agent.config.Config;
import com.mywork.agent.storage.ActivityRepository;
import com.mywork.agent.storage.TodoRepository;
import com.mywork.agent.storage.model.ActivityRecord;
import com.mywork.agent.storage.model.TodoItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 工作总结生成服务。
 *
 * 两种模式：
 * 1. writeLiveFile —— 持续运行模式：从数据库重建当天 MD 文件（活动时间线 + 待办 + 可选 AI 叙述总结）
 * 2. generateFinal —— 终态模式：跨天收尾 / 手动触发，调用 AI 生成完整终稿
 */
public class SummaryService {

    private static final Logger log = LoggerFactory.getLogger(SummaryService.class);
    private static final DateTimeFormatter DATE_CN = DateTimeFormatter.ofPattern("yyyy年MM月dd日");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DATETIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final Config config;
    private final AIService ai;
    private final ActivityRepository activityRepo;
    private final TodoRepository todoRepo;
    private final String livePromptTemplate;
    private final String finalPromptTemplate;

    /** 每天的 AI 叙述总结缓存（避免每次截图都调 AI） */
    private final Map<LocalDate, String> aiSummaryCache = new HashMap<>();

    public SummaryService(Config config, AIService ai,
                          ActivityRepository activityRepo, TodoRepository todoRepo) {
        this.config = config;
        this.ai = ai;
        this.activityRepo = activityRepo;
        this.todoRepo = todoRepo;
        this.livePromptTemplate = loadResource("prompts/live-summary.txt");
        this.finalPromptTemplate = loadResource("prompts/daily-summary.txt");
    }

    /**
     * 持续运行模式：重建并覆写当天的 MD 文件。
     *
     * @param date            日期
     * @param refreshAiSummary 是否重新调用 AI 生成叙述总结（false 则复用缓存）
     * @return 写入的文件路径；当天无记录返回 null
     */
    public Path writeLiveFile(LocalDate date, boolean refreshAiSummary) throws Exception {
        List<ActivityRecord> records = activityRepo.findByDate(date);
        if (records.isEmpty()) {
            log.debug("{} 无活动记录，跳过写 MD", date);
            return null;
        }

        List<TodoItem> dayTodos = todoRepo.findByDate(date.atStartOfDay());
        List<TodoItem> pendingTodos = todoRepo.findPending();

        // AI 叙述总结：按需刷新，否则复用缓存
        String aiSection;
        if (refreshAiSummary) {
            aiSection = generateAiSummarySection(date, records, pendingTodos);
            aiSummaryCache.put(date, aiSection);
            log.info("已刷新 {} 的 AI 叙述总结", date);
        } else {
            aiSection = aiSummaryCache.getOrDefault(date,
                    "> AI 总结将在下次刷新时生成（每 " + config.summaryAiRefreshInterval() + " 次截图刷新一次）\n");
        }

        String content = buildLiveMarkdown(date, records, dayTodos, pendingTodos, aiSection);
        return writeSummary(date, content);
    }

    /**
     * 终态模式：跨天收尾 / 手动触发，生成完整 AI 终稿并写入文件。
     */
    public Path generateFinal(LocalDate date) throws Exception {
        List<ActivityRecord> records = activityRepo.findByDate(date);
        if (records.isEmpty()) {
            log.warn("日期 {} 无任何活动记录，跳过总结生成", date);
            return null;
        }
        List<TodoItem> dayTodos = todoRepo.findByDate(date.atStartOfDay());
        List<TodoItem> pendingTodos = todoRepo.findPending();

        String prompt = buildFinalPrompt(date, records, dayTodos, pendingTodos);
        String summary = ai.generateText(prompt);
        String full = appendRawTodos(summary, dayTodos, pendingTodos);
        return writeSummary(date, full);
    }

    /** 清除某天的 AI 缓存（跨天收尾后可调用） */
    public void clearCache(LocalDate date) {
        aiSummaryCache.remove(date);
    }

    // ============ 构建 MD 内容 ============

    private String buildLiveMarkdown(LocalDate date, List<ActivityRecord> records,
                                     List<TodoItem> dayTodos, List<TodoItem> pendingTodos,
                                     String aiSection) {
        StringBuilder sb = new StringBuilder();
        sb.append("# 工作记录 — ").append(date.format(DATE_CN)).append("\n\n");

        LocalDateTime lastUpdate = records.get(records.size() - 1).getCaptureTime();
        sb.append("> 最后更新：").append(lastUpdate == null ? "?" : lastUpdate.format(DATETIME))
          .append(" ｜ 共 ").append(records.size()).append(" 条记录 ｜ 持续更新中\n\n");
        sb.append("---\n\n");

        // 一、活动时间线（从数据库重建，无需 AI）
        sb.append("## 一、活动时间线\n\n");
        appendTimeline(sb, records);

        // 二、AI 工作总结
        sb.append("\n---\n\n## 二、AI 工作总结\n\n");
        sb.append(aiSection).append("\n");

        // 三、待办事项
        sb.append("\n---\n\n## 三、待办事项\n\n");
        appendTodos(sb, dayTodos, pendingTodos);

        return sb.toString();
    }

    private void appendTimeline(StringBuilder sb, List<ActivityRecord> records) {
        String currentPeriod = null;
        for (ActivityRecord r : records) {
            String period = periodOf(r.getCaptureTime());
            if (!period.equals(currentPeriod)) {
                sb.append("### ").append(period).append("\n\n");
                currentPeriod = period;
            }
            String time = r.getCaptureTime() == null ? "??" : r.getCaptureTime().toLocalTime().format(TIME);
            sb.append("- **[").append(time).append("]** ").append(safe(r.getActivity()));
            sb.append("  `").append(safe(r.getCategory())).append("` ｜ ").append(safe(r.getApp()));
            if (r.getDetail() != null && !r.getDetail().isBlank()) {
                sb.append(" ｜ ").append(r.getDetail());
            }
            sb.append("\n");
        }
    }

    private void appendTodos(StringBuilder sb, List<TodoItem> dayTodos, List<TodoItem> pendingTodos) {
        sb.append("### 当天识别到的待办（").append(dayTodos.size()).append(" 条）\n\n");
        if (dayTodos.isEmpty()) {
            sb.append("- 无\n");
        } else {
            for (TodoItem t : dayTodos) {
                sb.append("- [ ] ").append(t.getContent())
                  .append("  *(").append(priorityCn(t.getPriority())).append(")*\n");
            }
        }
        sb.append("\n### 所有未完成待办（").append(pendingTodos.size()).append(" 条，含历史）\n\n");
        if (pendingTodos.isEmpty()) {
            sb.append("- 无\n");
        } else {
            for (TodoItem t : pendingTodos) {
                sb.append("- [ ] ").append(t.getContent())
                  .append("  *(").append(priorityCn(t.getPriority())).append("｜").append(safe(t.getSource())).append(")*\n");
            }
        }
    }

    // ============ AI 叙述总结 ============

    private String generateAiSummarySection(LocalDate date, List<ActivityRecord> records,
                                            List<TodoItem> pendingTodos) throws Exception {
        String recordsText = records.stream()
                .map(ActivityRecord::toSummaryLine)
                .collect(Collectors.joining("\n"));
        String until = records.get(records.size() - 1).getCaptureTime() == null ? "当前"
                : records.get(records.size() - 1).getCaptureTime().toLocalTime().format(TIME);

        StringBuilder todoInfo = new StringBuilder("\n\n[待办信息]\n");
        if (pendingTodos.isEmpty()) {
            todoInfo.append("无未完成待办\n");
        } else {
            for (TodoItem t : pendingTodos) {
                todoInfo.append("- ").append(t.getContent()).append(" (").append(priorityCn(t.getPriority())).append(")\n");
            }
        }

        String prompt = livePromptTemplate
                .replace("{{DATE}}", date.format(DATE_CN))
                .replace("{{UNTIL}}", until)
                .replace("{{RECORDS}}", recordsText) + todoInfo;
        return ai.generateText(prompt);
    }

    private String buildFinalPrompt(LocalDate date, List<ActivityRecord> records,
                                    List<TodoItem> dayTodos, List<TodoItem> pendingTodos) {
        String recordsText = records.stream()
                .map(ActivityRecord::toSummaryLine)
                .collect(Collectors.joining("\n"));
        StringBuilder todoInfo = new StringBuilder("\n\n[辅助信息 - 数据库中提取的待办]\n");
        todoInfo.append("当天发现的待办(").append(dayTodos.size()).append("条):\n");
        if (dayTodos.isEmpty()) {
            todoInfo.append("  无\n");
        } else {
            for (TodoItem t : dayTodos) {
                todoInfo.append("  - ").append(t.getContent()).append(" (").append(t.getPriority()).append(")\n");
            }
        }
        todoInfo.append("仍未完成的待办(").append(pendingTodos.size()).append("条):\n");
        if (pendingTodos.isEmpty()) {
            todoInfo.append("  无\n");
        } else {
            for (TodoItem t : pendingTodos) {
                todoInfo.append("  - ").append(t.getContent())
                        .append(" (").append(t.getPriority()).append(", 来源:").append(t.getSource()).append(")\n");
            }
        }
        return finalPromptTemplate
                .replace("{{DATE}}", date.format(DATE_CN))
                .replace("{{RECORDS}}", recordsText) + todoInfo;
    }

    private String appendRawTodos(String aiSummary, List<TodoItem> dayTodos, List<TodoItem> pendingTodos) {
        StringBuilder sb = new StringBuilder(aiSummary);
        sb.append("\n\n---\n\n## 附：原始待办清单\n\n### 当天截图识别到的待办\n");
        if (dayTodos.isEmpty()) {
            sb.append("- 无\n");
        } else {
            for (TodoItem t : dayTodos) sb.append("- ").append(t).append("\n");
        }
        sb.append("\n### 所有未完成待办（含历史）\n");
        if (pendingTodos.isEmpty()) {
            sb.append("- 无\n");
        } else {
            for (TodoItem t : pendingTodos) sb.append("- ").append(t).append("\n");
        }
        return sb.toString();
    }

    // ============ 工具方法 ============

    private String periodOf(LocalDateTime time) {
        if (time == null) return "其他";
        int h = time.getHour();
        if (h < 12) return "上午";
        if (h < 14) return "中午";
        if (h < 18) return "下午";
        return "晚上";
    }

    private String priorityCn(String p) {
        if (p == null) return "中";
        return switch (p.toUpperCase()) {
            case "HIGH" -> "高优先级";
            case "LOW" -> "低优先级";
            default -> "中优先级";
        };
    }

    private String safe(String s) {
        return s == null ? "" : s;
    }

    private Path writeSummary(LocalDate date, String content) throws IOException {
        Path dir = config.summaryOutputDir();
        Files.createDirectories(dir);
        Path file = dir.resolve(date.toString() + ".md");
        Files.writeString(file, content, StandardCharsets.UTF_8);
        log.info("已更新工作记录: {}", file.toAbsolutePath());
        return file;
    }

    private String loadResource(String path) {
        try (var in = getClass().getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                log.warn("未找到资源 {}", path);
                return "请根据以下工作记录生成工作总结：\n{{RECORDS}}\n日期：{{DATE}}";
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.warn("读取资源 {} 失败", path, e);
            return "请根据以下工作记录生成工作总结：\n{{RECORDS}}\n日期：{{DATE}}";
        }
    }
}
