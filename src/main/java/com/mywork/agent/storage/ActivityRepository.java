package com.mywork.agent.storage;

import com.mywork.agent.storage.model.ActivityRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 活动记录的增删查。
 */
public class ActivityRepository {

    private static final Logger log = LoggerFactory.getLogger(ActivityRepository.class);
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final DatabaseManager db;

    public ActivityRepository(DatabaseManager db) {
        this.db = db;
    }

    public void save(ActivityRecord r) throws SQLException {
        String sql = """
                INSERT INTO activity(id, capture_time, screenshot_path, activity, category, app, detail, confidence)
                VALUES(?,?,?,?,?,?,?,?)
                """;
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, r.getId());
            ps.setString(2, r.getCaptureTime() == null ? null : r.getCaptureTime().format(FMT));
            ps.setString(3, r.getScreenshotPath());
            ps.setString(4, r.getActivity());
            ps.setString(5, r.getCategory());
            ps.setString(6, r.getApp());
            ps.setString(7, r.getDetail());
            ps.setDouble(8, r.getConfidence());
            ps.executeUpdate();
        }
    }

    /** 查询某一天的所有活动记录（按时间升序） */
    public List<ActivityRecord> findByDate(LocalDate date) throws SQLException {
        String start = date.atStartOfDay().format(FMT);
        String end = date.plusDays(1).atStartOfDay().format(FMT);
        String sql = """
                SELECT id, capture_time, screenshot_path, activity, category, app, detail, confidence
                FROM activity
                WHERE capture_time >= ? AND capture_time < ?
                ORDER BY capture_time ASC
                """;
        List<ActivityRecord> list = new ArrayList<>();
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, start);
            ps.setString(2, end);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(map(rs));
                }
            }
        }
        return list;
    }

    /** 最近一条记录的时间（用于判断是否有数据） */
    public LocalDateTime latestCaptureTime() throws SQLException {
        String sql = "SELECT MAX(capture_time) FROM activity";
        try (Connection conn = db.getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            if (rs.next()) {
                String s = rs.getString(1);
                if (s != null && !s.isBlank()) {
                    return LocalDateTime.parse(s, FMT);
                }
            }
        }
        return null;
    }

    public int countByDate(LocalDate date) throws SQLException {
        String start = date.atStartOfDay().format(FMT);
        String end = date.plusDays(1).atStartOfDay().format(FMT);
        String sql = "SELECT COUNT(*) FROM activity WHERE capture_time >= ? AND capture_time < ?";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, start);
            ps.setString(2, end);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        }
        return 0;
    }

    private ActivityRecord map(ResultSet rs) throws SQLException {
        ActivityRecord r = new ActivityRecord();
        r.setId(rs.getString("id"));
        String t = rs.getString("capture_time");
        if (t != null && !t.isBlank()) r.setCaptureTime(LocalDateTime.parse(t, FMT));
        r.setScreenshotPath(rs.getString("screenshot_path"));
        r.setActivity(rs.getString("activity"));
        r.setCategory(rs.getString("category"));
        r.setApp(rs.getString("app"));
        r.setDetail(rs.getString("detail"));
        r.setConfidence(rs.getDouble("confidence"));
        return r;
    }
}
