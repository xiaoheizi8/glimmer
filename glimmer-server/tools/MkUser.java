import java.sql.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** 一次性冒烟助手：直插一个已知密码的邮箱用户（仅本地联调，用完即删）。 */
public class MkUser {
    public static void main(String[] a) throws Exception {
        String url = a[0], u = a[1], p = a[2], email = a[3], pass = a[4];
        String hash = new BCryptPasswordEncoder().encode(pass);
        try (Connection c = DriverManager.getConnection(url, u, p)) {
            long uid = 0;
            try (PreparedStatement q = c.prepareStatement("SELECT id FROM app_user WHERE email=?")) {
                q.setString(1, email);
                try (ResultSet rs = q.executeQuery()) {
                    if (rs.next()) uid = rs.getLong(1);
                }
            }
            if (uid > 0) {
                try (PreparedStatement up = c.prepareStatement("UPDATE app_user SET password_hash=? WHERE id=?")) {
                    up.setString(1, hash); up.setLong(2, uid); up.executeUpdate();
                }
            } else {
                try (PreparedStatement ins = c.prepareStatement(
                        "INSERT INTO app_user(email,password_hash,nickname,status,last_active_at) VALUES(?,?,?,0,now()) RETURNING id")) {
                    ins.setString(1, email); ins.setString(2, hash); ins.setString(3, "冒烟用户");
                    try (ResultSet rs = ins.executeQuery()) { rs.next(); uid = rs.getLong(1); }
                }
            }
            try (PreparedStatement s = c.prepareStatement(
                    "INSERT INTO user_setting(user_id,persona_code,care_enabled,max_care_per_day,consecutive_ignored,prefs) " +
                    "VALUES(?, 'guwen', true, 2, 0, '{}'::jsonb) ON CONFLICT(user_id) DO NOTHING")) {
                s.setLong(1, uid); s.executeUpdate();
            }
            System.out.println("uid=" + uid);
        }
    }
}
