package com.mywork.agent.scheduler;

import com.mywork.agent.ai.AIService;
import com.mywork.agent.ai.AnalysisResult;
import com.mywork.agent.config.Config;
import com.mywork.agent.screenshot.ScreenshotService;
import com.mywork.agent.storage.ActivityRepository;
import com.mywork.agent.storage.TodoRepository;
import com.mywork.agent.storage.model.ActivityRecord;
import com.mywork.agent.storage.model.TodoItem;
import com.mywork.agent.summary.SummaryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Agent 调度核心 —— 单进程持续运行模式。
 *
 * 每 N 秒（默认 600 = 10 分钟）执行一次：
 *   1. 截图 + AI 视觉分析
 *   2. 存入数据库，提取待办
 *   3. 重建并覆写当天的 MD 文件（活动时间线 + 待办 + 定时刷新的 AI 叙述总结）
 *
 * 跨天时：为新一天创建新 MD 文件，并为刚结束的一天生成 AI 终稿收尾。
 */
public class AgentScheduler {

    private static final Logger log = LoggerFactory.getLogger(AgentScheduler.class);

    private final Config config;
    private final ScreenshotService screenshotService;
    private final AIService ai;
    private final ActivityRepository activityRepo;
    private final TodoRepository todoRepo;
    private final SummaryService summaryService;

    private final ScheduledExecutorService executor;

    /** 当前所在日期，用于检测跨天 */
    private volatile LocalDate currentDate;
    /** 当天截图计数，用于控制 AI 叙述总结的刷新频率 */
    private final AtomicInteger captureCount = new AtomicInteger(0);

    public AgentScheduler(Config config, ScreenshotService screenshotService, AIService ai,
                          ActivityRepository activityRepo, TodoRepository todoRepo,
                          SummaryService summaryService) {
        this.config = config;
        this.screenshotService = screenshotService;
        this.ai = ai;
        this.activityRepo = activityRepo;
        this.todoRepo = todoRepo;
        this.summaryService = summaryService;
        this.currentDate = LocalDate.now();
        this.executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "agent-worker");
            t.setDaemon(false);
            return t;
        });
    }

    /** 启动调度 */
    public void start() {
        int interval = config.screenshotIntervalSeconds();
        log.info("Agent 启动：每 {} 秒截图分析并更新工作记录 MD（单进程持续运行）", interval);
        log.info("AI 叙述总结每 {} 次截图刷新一次", config.summaryAiRefreshInterval() <= 0 ? "不" : config.summaryAiRefreshInterval());
        // 启动后立即执行一次，之后按固定间隔执行
        executor.scheduleAtFixedRate(this::tick, 3, interval, TimeUnit.SECONDS);
    }

    /** 单次循环：截图分析 + 更新 MD + 跨天处理 */
    private void tick() {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        LocalDate today = now.toLocalDate();

        // 检测跨天：为新一天开始，并为前一天生成 AI 终稿收尾
        if (!today.equals(currentDate)) {
            log.info("检测到跨天：{} → {}，为前一天生成 AI 终稿收尾", currentDate, today);
            finalizeDay(currentDate);
            currentDate = today;
            captureCount.set(0);
        }

        captureAndAnalyze(now);

        // 更新当天的 MD 文件
        updateLiveFile(today);
    }

    /** 截图 + AI 分析 + 存库 + 提取待办 */
    private void captureAndAnalyze(LocalDateTime now) {
        try {
            String relPath = screenshotService.capture(now);
            if (relPath == null) {
                log.warn("截图失败，跳过本次分析");
                return;
            }

            byte[] imageBytes = screenshotService.readBytes(relPath);
            AnalysisResult result = ai.analyzeScreenshot(imageBytes, config.screenshotFormat());

            // 跳过屏幕不可用的记录
            if ("break".equalsIgnoreCase(result.getCategory())
                    && result.getActivity() != null && result.getActivity().contains("不可用")) {
                log.info("屏幕不可用，跳过记录: {}", result.getActivity());
                return;
            }

            ActivityRecord record = ActivityRecord.of(now, relPath,
                    result.getActivity(), result.getCategory(), result.getApp(),
                    result.getDetail(), result.getConfidence());
            activityRepo.save(record);

            log.info("[{}] 记录活动: {} ({})",
                    now.toLocalTime(), result.getActivity(), result.getCategory());

            if (result.hasTodos()) {
                saveTodos(result.getTodos(), record.getId(), now);
            }
        } catch (Exception e) {
            log.error("截图分析流程异常", e);
        }
    }

    /** 更新当天的 MD 文件；按配置频率刷新 AI 叙述总结 */
    private void updateLiveFile(LocalDate today) {
        int count = captureCount.incrementAndGet();
        int refreshInterval = config.summaryAiRefreshInterval();
        boolean refreshAi = refreshInterval > 0 && (count == 1 || count % refreshInterval == 0);
        try {
            Path file = summaryService.writeLiveFile(today, refreshAi);
            if (file != null) {
                log.info("工作记录已更新 → {}（第{}次，AI总结{}）",
                        file.getFileName(), count, refreshAi ? "已刷新" : "未刷新");
            }
        } catch (Exception e) {
            log.error("更新工作记录 MD 失败", e);
        }
    }

    /** 跨天收尾：为刚结束的一天生成完整的 AI 终稿 */
    private void finalizeDay(LocalDate date) {
        try {
            summaryService.clearCache(date);
            Path file = summaryService.generateFinal(date);
            if (file != null) {
                log.info("已为 {} 生成 AI 终稿: {}", date, file.getFileName());
            }
        } catch (Exception e) {
            log.error("跨天收尾总结生成失败: {}", date, e);
        }
    }

    private void saveTodos(List<String> todos, String activityId, LocalDateTime when) {
        List<TodoItem> existing;
        try {
            existing = todoRepo.findPending();
        } catch (Exception e) {
            log.warn("查询已有待办失败，将直接保存", e);
            existing = List.of();
        }

        int added = 0;
        for (String text : todos) {
            String normalized = normalize(text);
            if (normalized.isBlank()) continue;
            boolean dup = false;
            for (TodoItem ex : existing) {
                String exNorm = normalize(ex.getContent());
                if (exNorm.equalsIgnoreCase(normalized)
                        || exNorm.contains(normalized)
                        || normalized.contains(exNorm)) {
                    dup = true;
                    break;
                }
            }
            if (dup) continue;

            try {
                String priority = guessPriority(text);
                todoRepo.save(TodoItem.pending(text, activityId, when, priority, "截图识别"));
                added++;
            } catch (Exception e) {
                log.warn("保存待办失败: {}", text, e);
            }
        }
        if (added > 0) {
            log.info("新增 {} 条待办", added);
        }
    }

    private String normalize(String s) {
        return s == null ? "" : s.trim().replaceAll("\\s+", " ").toLowerCase();
    }

    private String guessPriority(String text) {
        String l = text.toLowerCase();
        if (l.contains("紧急") || l.contains("urgent") || l.contains("立即") || l.contains("马上")
                || l.contains("asap") || l.contains("今天") || l.contains("deadline")) {
            return "HIGH";
        }
        return "MEDIUM";
    }

    /** 单次截图+分析（供 test-ai 命令调用） */
    public void runOnce() {
        captureAndAnalyze(LocalDateTime.now().withNano(0));
    }

    public void shutdown() {
        log.info("正在关闭 Agent...");
        executor.shutdownNow();
    }
}
