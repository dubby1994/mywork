package com.mywork.agent.storage.model;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * 一次截图分析记录
 */
public class ActivityRecord {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private String id;
    private LocalDateTime captureTime;
    private String screenshotPath;
    private String activity;     // 简短活动描述
    private String category;     // 工作类别
    private String app;          // 应用/网站
    private String detail;       // 详情
    private double confidence;

    public ActivityRecord() {
        this.id = UUID.randomUUID().toString();
    }

    public static ActivityRecord of(LocalDateTime captureTime, String screenshotPath,
                                    String activity, String category, String app,
                                    String detail, double confidence) {
        ActivityRecord r = new ActivityRecord();
        r.captureTime = captureTime;
        r.screenshotPath = screenshotPath;
        r.activity = activity;
        r.category = category;
        r.app = app;
        r.detail = detail;
        r.confidence = confidence;
        return r;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public LocalDateTime getCaptureTime() { return captureTime; }
    public void setCaptureTime(LocalDateTime captureTime) { this.captureTime = captureTime; }

    public String getScreenshotPath() { return screenshotPath; }
    public void setScreenshotPath(String screenshotPath) { this.screenshotPath = screenshotPath; }

    public String getActivity() { return activity; }
    public void setActivity(String activity) { this.activity = activity; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public String getApp() { return app; }
    public void setApp(String app) { this.app = app; }

    public String getDetail() { return detail; }
    public void setDetail(String detail) { this.detail = detail; }

    public double getConfidence() { return confidence; }
    public void setConfidence(double confidence) { this.confidence = confidence; }

    /** 用于拼接到总结 prompt 中的紧凑文本行 */
    public String toSummaryLine() {
        String time = captureTime == null ? "?" : captureTime.toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"));
        String detailStr = (detail == null || detail.isBlank()) ? "" : " | " + detail;
        return String.format("[%s] %s | %s | %s%s", time, activity, category, app, detailStr);
    }

    @Override
    public String toString() {
        return "ActivityRecord{" + (captureTime == null ? "" : captureTime.format(FMT)) +
                ": " + activity + " (" + category + ") " + app + "}";
    }
}
