package com.mywork.agent.ai;

/**
 * AI 服务接口
 */
public interface AIService {

    /**
     * 分析一张截图，返回结构化分析结果。
     */
    AnalysisResult analyzeScreenshot(byte[] imageBytes, String imageFormat) throws Exception;

    /**
     * 纯文本生成（用于生成每日总结）。
     */
    String generateText(String prompt) throws Exception;
}
