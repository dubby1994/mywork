package com.mywork.agent;

import com.mywork.agent.ai.AIService;
import com.mywork.agent.ai.OpenAICompatibleVisionService;
import com.mywork.agent.config.Config;
import com.mywork.agent.screenshot.ScreenshotService;
import com.mywork.agent.scheduler.AgentScheduler;
import com.mywork.agent.storage.ActivityRepository;
import com.mywork.agent.storage.DatabaseManager;
import com.mywork.agent.storage.TodoRepository;
import com.mywork.agent.storage.model.TodoItem;
import com.mywork.agent.summary.SummaryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

/**
 * MyWork AI Agent 入口。
 *
 * 用法:
 *   java -jar mywork-agent.jar                 # 默认运行 agent 模式（持续截图分析）
 *   java -jar mywork-agent.jar agent           # 同上
 *   java -jar mywork-agent.jar summary         # 生成昨天的总结
 *   java -jar mywork-agent.jar summary 2026-07-08  # 生成指定日期的总结
 *   java -jar mywork-agent.jar summary today   # 生成今天的总结
 *   java -jar mywork-agent.jar todos           # 查看所有未完成待办
 *   java -jar mywork-agent.jar done <id>       # 标记某条待办为完成
 *   java -jar mywork-agent.jar test-shot       # 仅测试截图功能
 *   java -jar mywork-agent.jar test-ai         # 截一张图并用 AI 分析一次（单次测试）
 */
public class Main {

    private static final Logger log = LoggerFactory.getLogger(Main.class);

    public static void main(String[] args) {
        String mode = (args.length == 0) ? "agent" : args[0].toLowerCase();
        log.info("启动命令: {} (参数: {})", mode, args.length > 1 ? String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)) : "无");
        try {
            switch (mode) {
                case "agent" -> runAgent();
                case "summary" -> runSummary(argOr(args, 1, null));
                case "todos" -> listTodos();
                case "done" -> markDone(args);
                case "test-shot" -> testShot();
                case "test-ai" -> testAi();
                case "help", "-h", "--help" -> printHelp();
                default -> {
                    log.warn("未知命令: {}", mode);
                    System.err.println("未知命令: " + mode);
                    printHelp();
                    System.exit(1);
                }
            }
        } catch (Exception e) {
            log.error("执行失败", e);
            System.exit(1);
        }
    }

    /** 持续运行：每 2 分钟截图分析 + 定时生成每日总结 */
    private static void runAgent() throws Exception {
        Components c = Components.boot();
        AgentScheduler scheduler = new AgentScheduler(c.config, c.screenshot, c.ai,
                c.activityRepo, c.todoRepo, c.summary);
        scheduler.start();

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            scheduler.shutdown();
            c.db.close();
            log.info("Agent 已停止");
        }));

        log.info("MyWork Agent 运行中。按 Ctrl+C 退出。");
        Thread.currentThread().join();
    }

    /** 生成总结（终态模式，手动触发） */
    private static void runSummary(String dateArg) throws Exception {
        Components c = Components.boot();
        LocalDate date = resolveDate(dateArg);
        log.info("开始生成 {} 的工作总结", date);
        Path file = c.summary.generateFinal(date);
        if (file != null) {
            log.info("工作总结已生成: {}", file.toAbsolutePath());
            System.out.println("总结已生成: " + file.toAbsolutePath());
        } else {
            log.warn("日期 {} 无活动记录，未生成总结", date);
            System.out.println("日期 " + date + " 无活动记录，未生成总结。");
        }
        c.db.close();
    }

    /** 列出待办 */
    private static void listTodos() throws Exception {
        Components c = Components.boot();
        List<TodoItem> todos = c.todoRepo.findPending();
        if (todos.isEmpty()) {
            System.out.println("没有未完成的待办。");
        } else {
            System.out.println("=== 未完成待办 (" + todos.size() + " 条) ===");
            for (TodoItem t : todos) {
                System.out.printf("[%d] %s  (优先级:%s, 来源:%s, 发现:%s)%n",
                        t.getId(), t.getContent(), t.getPriority(), t.getSource(),
                        t.getDiscoveredAt());
            }
        }
        c.db.close();
    }

    /** 标记待办完成 */
    private static void markDone(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("用法: done <id>");
            System.exit(1);
        }
        int id = Integer.parseInt(args[1]);
        Components c = Components.boot();
        boolean ok = c.todoRepo.updateStatus(id, "DONE");
        if (ok) {
            log.info("待办 {} 已标记完成", id);
            System.out.println("已标记完成: " + id);
        } else {
            log.warn("未找到待办: {}", id);
            System.out.println("未找到待办: " + id);
        }
        c.db.close();
    }

    /** 测试截图 */
    private static void testShot() throws Exception {
        Config config = new Config();
        config.initDirs();
        ScreenshotService s = new ScreenshotService(config);
        String path = s.capture(java.time.LocalDateTime.now());
        if (path != null) {
            log.info("截图测试成功: {}", path);
            System.out.println("截图成功: " + path);
        } else {
            log.error("截图测试失败");
            System.out.println("截图失败");
        }
    }

    /** 单次截图+AI分析测试 */
    private static void testAi() throws Exception {
        Components c = Components.boot();
        AgentScheduler scheduler = new AgentScheduler(c.config, c.screenshot, c.ai,
                c.activityRepo, c.todoRepo, c.summary);
        scheduler.runOnce();
        // 截图分析后立即更新一次当天 MD
        c.summary.writeLiveFile(LocalDate.now(), true);
        Thread.sleep(2000);
        c.db.close();
        log.info("单次 AI 分析测试完成");
        System.out.println("单次测试完成，查看 data/summaries/ 和日志。");
    }

    private static LocalDate resolveDate(String arg) {
        if (arg == null || arg.isBlank()) return LocalDate.now().minusDays(1);
        if (arg.equalsIgnoreCase("today")) return LocalDate.now();
        if (arg.equalsIgnoreCase("yesterday")) return LocalDate.now().minusDays(1);
        return LocalDate.parse(arg);
    }

    private static String argOr(String[] args, int i, String def) {
        return (args.length > i) ? args[i] : def;
    }

    private static void printHelp() {
        System.out.println("""
                MyWork AI Agent - 自动截图分析并持续更新工作记录

                命令:
                  agent (默认)          单进程持续运行：每10分钟截图分析 + 更新当天 MD 文件，跨天自动切换新文件
                  summary [date]        手动生成某天的完整 AI 终稿总结 (默认昨天；可传 2026-07-09 / today / yesterday)
                  todos                 查看所有未完成待办
                  done <id>             标记某条待办为完成
                  test-shot             仅测试截图功能
                  test-ai               截一张图用 AI 分析一次，并生成当天 MD（单次测试）

                运行模式:
                  单进程持续运行，无需额外调度。每天生成一个 Markdown 文件 data/summaries/YYYY-MM-DD.md，
                  每次截图后实时更新（活动时间线 + 待办），AI 叙述总结每小时刷新一次。
                  跨天时自动为新一天创建新文件，并为前一天生成 AI 终稿收尾。

                配置:
                  编辑 src/main/resources/config.properties (打包后用 -D 参数覆盖)
                  本地 Ollama 无需 API Key；云服务需填写 ai.api.key

                示例:
                  java -jar mywork-agent.jar
                  java -jar mywork-agent.jar summary today
                  java -jar mywork-agent.jar done 3
                """);
    }

    /** 组装各组件 */
    private static class Components {
        Config config;
        DatabaseManager db;
        ScreenshotService screenshot;
        AIService ai;
        ActivityRepository activityRepo;
        TodoRepository todoRepo;
        SummaryService summary;

        static Components boot() throws Exception {
            Components c = new Components();
            c.config = new Config();
            c.config.initDirs();
            c.db = new DatabaseManager(c.config.storageDir());
            c.db.init();
            c.activityRepo = new ActivityRepository(c.db);
            c.todoRepo = new TodoRepository(c.db);
            c.screenshot = new ScreenshotService(c.config);
            c.ai = new OpenAICompatibleVisionService(c.config);
            c.summary = new SummaryService(c.config, c.ai, c.activityRepo, c.todoRepo);
            return c;
        }
    }
}
