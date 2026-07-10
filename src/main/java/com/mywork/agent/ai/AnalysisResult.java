package com.mywork.agent.ai;

import java.util.List;

/**
 * AI 对单张截图的分析结果（对应 screenshot-analysis.txt 的 JSON 输出）
 */
public class AnalysisResult {

    private String activity;
    private String category;
    private String app;
    private String detail;
    private List<String> todos;
    private double confidence;

    public String getActivity() { return activity; }
    public void setActivity(String activity) { this.activity = activity; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public String getApp() { return app; }
    public void setApp(String app) { this.app = app; }

    public String getDetail() { return detail; }
    public void setDetail(String detail) { this.detail = detail; }

    public List<String> getTodos() { return todos; }
    public void setTodos(List<String> todos) { this.todos = todos; }

    public double getConfidence() { return confidence; }
    public void setConfidence(double confidence) { this.confidence = confidence; }

    public boolean hasTodos() {
        return todos != null && !todos.isEmpty();
    }
}
