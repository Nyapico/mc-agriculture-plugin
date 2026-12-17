package com.syatiku.agriculture.level;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import org.bukkit.configuration.file.FileConfiguration;

/**
 * 農業レベルの MySQL 保存。
 *
 * <p>hub / main / sigen で持ち物が共有されているので、レベルも共有でなければ
 * 「鯖を移ったらレベルが違う」という苦情になる。loginbonus / cratestats と同じ
 * {@code minecraft} に置く。</p>
 *
 * <p>持つのは累計経験値だけ。レベルは {@link LevelCurve} で毎回計算する。</p>
 */
public final class LevelStorage {

    private final String url;
    private final String username;
    private final String password;

    public LevelStorage(FileConfiguration config) {
        String host = config.getString("levels.database.host", "127.0.0.1");
        int port = config.getInt("levels.database.port", 3306);
        String db = config.getString("levels.database.name", "minecraft");
        boolean useSsl = config.getBoolean("levels.database.useSSL", false);
        boolean allowPublicKeyRetrieval = config.getBoolean("levels.database.allowPublicKeyRetrieval", true);
        // utf8mb4 と書くと接続そのものが失敗する。JDBC が期待するのは UTF-8
        String charset = config.getString("levels.database.charset", "UTF-8");
        String timezone = config.getString("levels.database.serverTimezone", "Asia/Tokyo");

        this.url = "jdbc:mysql://" + host + ":" + port + "/" + db
                + "?useSSL=" + useSsl
                + "&allowPublicKeyRetrieval=" + allowPublicKeyRetrieval
                + "&useUnicode=true"
                + "&characterEncoding=" + charset
                + "&serverTimezone=" + timezone;
        this.username = config.getString("levels.database.username", "root");
        this.password = config.getString("levels.database.password", "");
    }

    private Connection open() throws SQLException {
        return DriverManager.getConnection(url, username, password);
    }

    public void createTables() throws SQLException {
        String sql = """
                CREATE TABLE IF NOT EXISTS agriculture_levels (
                  player_uuid CHAR(36) NOT NULL PRIMARY KEY,
                  player_name VARCHAR(32) NOT NULL,
                  total_exp BIGINT NOT NULL DEFAULT 0,
                  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
                    ON UPDATE CURRENT_TIMESTAMP
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """;
        try (Connection c = open(); Statement st = c.createStatement()) {
            st.executeUpdate(sql);
        }
    }

    /** 累計経験値。未登録なら 0。 */
    public long load(UUID uuid) throws SQLException {
        String sql = "SELECT total_exp FROM agriculture_levels WHERE player_uuid = ?";
        try (Connection c = open(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        }
    }

    /**
     * 経験値を加算する。
     *
     * <p>SET ではなく加算にしているのは、2 台で同時に収穫したときに片方の更新が
     * 消えないようにするため。返り値は加算後の累計。</p>
     */
    public long add(UUID uuid, String name, long delta) throws SQLException {
        String upsert = "INSERT INTO agriculture_levels (player_uuid, player_name, total_exp) "
                + "VALUES (?, ?, ?) "
                + "ON DUPLICATE KEY UPDATE total_exp = total_exp + VALUES(total_exp), "
                + "player_name = VALUES(player_name)";
        try (Connection c = open(); PreparedStatement ps = c.prepareStatement(upsert)) {
            ps.setString(1, uuid.toString());
            ps.setString(2, name);
            ps.setLong(3, delta);
            ps.executeUpdate();
        }
        return load(uuid);
    }

    /** 運営が値を直接置き換える用。 */
    public void set(UUID uuid, String name, long totalExp) throws SQLException {
        String upsert = "INSERT INTO agriculture_levels (player_uuid, player_name, total_exp) "
                + "VALUES (?, ?, ?) "
                + "ON DUPLICATE KEY UPDATE total_exp = VALUES(total_exp), player_name = VALUES(player_name)";
        try (Connection c = open(); PreparedStatement ps = c.prepareStatement(upsert)) {
            ps.setString(1, uuid.toString());
            ps.setString(2, name);
            ps.setLong(3, Math.max(0L, totalExp));
            ps.executeUpdate();
        }
    }
}
