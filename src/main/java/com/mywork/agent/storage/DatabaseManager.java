package com.mywork.agent.storage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * SQLite 数据库管理：连接、建表。
 */
public class DatabaseManager {

    private static final Logger log = LoggerFactory.getLogger(DatabaseManager.class);

    private final Path dbPath;
    private Connection sharedConnection;

    public DatabaseManager(Path storageDir) {
        this.dbPath = storageDir.resolve("mywork.db");
    }

    public synchronized Connection getConnection() throws SQLException {
        if (sharedConnection == null || sharedConnection.isClosed()) {
            sharedConnection = DriverManager.getConnection("jdbc:sqlite:" + dbPath.toString());
            sharedConnection.setAutoCommit(true);
            try (Statement st = sharedConnection.createStatement()) {
                st.execute("PRAGMA journal_mode=WAL;");
                st.execute("PRAGMA synchronous=NORMAL;");
            }
        }
        return sharedConnection;
    }

    public void init() throws SQLException {
        try (Connection conn = getConnection(); Statement st = conn.createStatement()) {
            st.execute("""
                    CREATE TABLE IF NOT EXISTS activity (
                        id TEXT PRIMARY KEY,
                        capture_time TEXT NOT NULL,
                        screenshot_path TEXT,
                        activity TEXT,
                        category TEXT,
                        app TEXT,
                        detail TEXT,
                        confidence REAL
                    );
                    """);
            st.execute("CREATE INDEX IF NOT EXISTS idx_activity_time ON activity(capture_time);");
            st.execute("CREATE INDEX IF NOT EXISTS idx_activity_category ON activity(category);");

            st.execute("""
                    CREATE TABLE IF NOT EXISTS todo (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        content TEXT NOT NULL,
                        source_activity_id TEXT,
                        discovered_at TEXT NOT NULL,
                        status TEXT NOT NULL DEFAULT 'PENDING',
                        priority TEXT DEFAULT 'MEDIUM',
                        source TEXT
                    );
                    """);
            st.execute("CREATE INDEX IF NOT EXISTS idx_todo_status ON todo(status);");
            st.execute("CREATE INDEX IF NOT EXISTS idx_todo_discovered ON todo(discovered_at);");
        }
        log.info("数据库已初始化: {}", dbPath);
    }

    public void close() {
        try {
            if (sharedConnection != null && !sharedConnection.isClosed()) {
                sharedConnection.close();
            }
        } catch (SQLException e) {
            log.warn("关闭数据库连接失败", e);
        }
    }
}
