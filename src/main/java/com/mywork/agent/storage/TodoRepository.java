package com.mywork.agent.storage;

import com.mywork.agent.storage.model.TodoItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 待办事项的增删改查。
 */
public class TodoRepository {

    private static final Logger log = LoggerFactory.getLogger(TodoRepository.class);
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final DatabaseManager db;

    public TodoRepository(DatabaseManager db) {
        this.db = db;
    }

    public void save(TodoItem t) throws SQLException {
        String sql = """
                INSERT INTO todo(content, source_activity_id, discovered_at, status, priority, source)
                VALUES(?,?,?,?,?,?)
                """;
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, t.getContent());
            ps.setString(2, t.getSourceActivityId());
            ps.setString(3, t.getDiscoveredAt() == null ? LocalDateTime.now().format(FMT) : t.getDiscoveredAt().format(FMT));
            ps.setString(4, t.getStatus());
            ps.setString(5, t.getPriority());
            ps.setString(6, t.getSource());
            ps.executeUpdate();
        }
    }

    /** 所有未完成的待办 */
    public List<TodoItem> findPending() throws SQLException {
        String sql = """
                SELECT id, content, source_activity_id, discovered_at, status, priority, source
                FROM todo
                WHERE status = 'PENDING'
                ORDER BY
                    CASE priority WHEN 'HIGH' THEN 0 WHEN 'MEDIUM' THEN 1 ELSE 2 END,
                    discovered_at ASC
                """;
        List<TodoItem> list = new ArrayList<>();
        try (Connection conn = db.getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) list.add(map(rs));
        }
        return list;
    }

    /** 某一天发现的待办 */
    public List<TodoItem> findByDate(LocalDateTime dayStart) throws SQLException {
        String start = dayStart.toLocalDate().atStartOfDay().format(FMT);
        String end = dayStart.toLocalDate().plusDays(1).atStartOfDay().format(FMT);
        String sql = """
                SELECT id, content, source_activity_id, discovered_at, status, priority, source
                FROM todo
                WHERE discovered_at >= ? AND discovered_at < ?
                ORDER BY discovered_at ASC
                """;
        List<TodoItem> list = new ArrayList<>();
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, start);
            ps.setString(2, end);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(map(rs));
            }
        }
        return list;
    }

    public boolean updateStatus(int id, String status) throws SQLException {
        String sql = "UPDATE todo SET status=? WHERE id=?";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status);
            ps.setInt(2, id);
            return ps.executeUpdate() > 0;
        }
    }

    private TodoItem map(ResultSet rs) throws SQLException {
        TodoItem t = new TodoItem();
        t.setId(rs.getInt("id"));
        t.setContent(rs.getString("content"));
        t.setSourceActivityId(rs.getString("source_activity_id"));
        String d = rs.getString("discovered_at");
        if (d != null && !d.isBlank()) t.setDiscoveredAt(LocalDateTime.parse(d, FMT));
        t.setStatus(rs.getString("status"));
        t.setPriority(rs.getString("priority"));
        t.setSource(rs.getString("source"));
        return t;
    }
}
