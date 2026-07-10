package com.mywork.agent.screenshot;

import com.mywork.agent.config.Config;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.FileImageOutputStream;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Iterator;

/**
 * 截图服务：使用 java.awt.Robot 捕获主屏幕，按比例缩放后保存为图片文件。
 */
public class ScreenshotService {

    private static final Logger log = LoggerFactory.getLogger(ScreenshotService.class);

    private final Config config;
    private final Robot robot;
    private final Rectangle screenBounds;

    public ScreenshotService(Config config) throws AWTException {
        this.config = config;
        this.robot = new Robot();
        GraphicsDevice gd = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice();
        GraphicsConfiguration gc = gd.getDefaultConfiguration();
        this.screenBounds = gc.getBounds();
        log.info("截图服务初始化，屏幕区域: {}x{}", (int) screenBounds.getWidth(), (int) screenBounds.getHeight());
    }

    /**
     * 捕获一张屏幕截图并保存。
     * @return 截图文件的相对路径，失败返回 null
     */
    public String capture(LocalDateTime when) {
        try {
            BufferedImage full = robot.createScreenCapture(screenBounds);
            BufferedImage scaled = scale(full, config.screenshotScale());

            Path dir = config.storageDir().resolve("screenshots")
                    .resolve(when.toLocalDate().toString());
            Files.createDirectories(dir);

            String ext = config.screenshotFormat();
            String fileName = when.format(DateTimeFormatter.ofPattern("HH-mm-ss")) + "." + ext;
            Path file = dir.resolve(fileName);

            if ("jpg".equals(ext) || "jpeg".equals(ext)) {
                writeJpeg(scaled, file.toFile(), config.screenshotJpgQuality());
            } else {
                ImageIO.write(scaled, ext, file.toFile());
            }

            // 返回相对存储目录的路径，便于总结时引用
            String rel = config.storageDir().relativize(file).toString().replace('\\', '/');
            log.debug("截图已保存: {}", file);
            return rel;
        } catch (Exception e) {
            log.error("截图失败", e);
            return null;
        }
    }

    /** 公开方法：读取一张截图为字节数组（供 AI 服务上传） */
    public byte[] readBytes(String relativePath) throws IOException {
        Path file = config.storageDir().resolve(relativePath);
        return Files.readAllBytes(file);
    }

    private BufferedImage scale(BufferedImage src, double scale) {
        if (scale >= 1.0) return src;
        int w = (int) Math.max(1, src.getWidth() * scale);
        int h = (int) Math.max(1, src.getHeight() * scale);
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        // 高质量渲染：双三次插值 + 质量优先 + 抗锯齿，缩小图像时保留更多文字细节
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_COLOR_RENDERING, RenderingHints.VALUE_COLOR_RENDER_QUALITY);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    private void writeJpeg(BufferedImage image, File output, float quality) throws IOException {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpg");
        if (!writers.hasNext()) {
            ImageIO.write(image, "jpg", output);
            return;
        }
        ImageWriter writer = writers.next();
        ImageWriteParam param = writer.getDefaultWriteParam();
        param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        param.setCompressionQuality(quality);
        try (FileImageOutputStream out = new FileImageOutputStream(output)) {
            writer.setOutput(out);
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
    }

    /** 用于手动测试 */
    public static void main(String[] args) throws Exception {
        Config c = new Config();
        c.initDirs();
        ScreenshotService s = new ScreenshotService(c);
        String path = s.capture(LocalDateTime.now());
        System.out.println("saved: " + path);
    }
}
