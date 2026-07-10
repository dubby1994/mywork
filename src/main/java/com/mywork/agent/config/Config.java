package com.mywork.agent.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/**
 * 配置加载器：从 classpath 的 config.properties 读取配置，
 * 并允许通过同名系统属性 / 环境变量覆盖。
 */
public class Config {

    private static final Logger log = LoggerFactory.getLogger(Config.class);

    private final Properties props = new Properties();

    public Config() {
        this("config.properties");
    }

    public Config(String classpathResource) {
        try (InputStream in = Config.class.getClassLoader().getResourceAsStream(classpathResource)) {
            if (in != null) {
                // 必须用 UTF-8 Reader 读取，Properties.load(InputStream) 按 ISO-8859-1 解码会导致中文乱码
                try (var reader = new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)) {
                    props.load(reader);
                }
                log.info("已加载配置文件: {}", classpathResource);
            } else {
                log.warn("未在 classpath 找到 {}，使用默认值 + 系统属性", classpathResource);
            }
        } catch (IOException e) {
            log.error("加载配置文件失败", e);
        }
    }

    public String get(String key, String defaultValue) {
        // 优先级: 系统属性 > 环境变量 > 配置文件 > 默认值
        String val = System.getProperty(key);
        if (val == null || val.isBlank()) {
            val = System.getenv(key.replace('.', '_').toUpperCase());
        }
        if (val == null || val.isBlank()) {
            val = props.getProperty(key);
        }
        return (val == null || val.isBlank()) ? defaultValue : val;
    }

    public int getInt(String key, int defaultValue) {
        try {
            return Integer.parseInt(get(key, String.valueOf(defaultValue)).trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    public double getDouble(String key, double defaultValue) {
        try {
            return Double.parseDouble(get(key, String.valueOf(defaultValue)).trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    public boolean getBoolean(String key, boolean defaultValue) {
        return Boolean.parseBoolean(get(key, String.valueOf(defaultValue)).trim());
    }

    // ---- 便捷访问方法 ----

    public String apiKey() {
        return get("ai.api.key", "");
    }

    public String aiBaseUrl() {
        return get("ai.base.url", "https://dashscope.aliyuncs.com/compatible-mode/v1");
    }

    public String aiModel() {
        return get("ai.model", "qwen-vl-max");
    }

    public int aiTimeoutSeconds() {
        return getInt("ai.timeout.seconds", 60);
    }

    public int screenshotIntervalSeconds() {
        return getInt("screenshot.interval.seconds", 120);
    }

    public double screenshotScale() {
        return getDouble("screenshot.scale", 0.6);
    }

    public String screenshotFormat() {
        return get("screenshot.format", "jpg").toLowerCase();
    }

    public float screenshotJpgQuality() {
        return (float) getDouble("screenshot.jpg.quality", 0.8);
    }

    public Path storageDir() {
        return Paths.get(get("storage.dir", "./data"));
    }

    public String summaryDailyTime() {
        return get("summary.daily.time", "").trim();
    }

    /** AI 叙述总结的刷新频率：每隔 N 次截图刷新一次；0=从不 */
    public int summaryAiRefreshInterval() {
        return getInt("summary.ai.refresh.interval", 6);
    }

    public Path summaryOutputDir() {
        return storageDir().resolve(get("summary.output.dir", "summaries"));
    }

    public boolean debugPrintAnalysis() {
        return getBoolean("debug.print.analysis", true);
    }

    /** 初始化数据目录 */
    public void initDirs() throws IOException {
        Files.createDirectories(storageDir());
        Files.createDirectories(storageDir().resolve("screenshots"));
        Files.createDirectories(summaryOutputDir());
        Files.createDirectories(Paths.get("logs"));
    }
}
