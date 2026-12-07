import java.sql.*;
import org.springframework.security.crypto.bcrypt.BCrypt;

public class QSetPwd {
    public static void main(String[] a) throws Exception {
        // args: url user pass newPlain
        try (Connection c = DriverManager.getConnection(a[0], a[1], a[2])) {
            String hash = BCrypt.hashpw(a[3], BCrypt.gensalt(10));
            try (PreparedStatement p = c.prepareStatement(
                    "UPDATE app_user SET password_hash=? WHERE id=2")) {
                p.setString(1, hash);
                System.out.println("rows=" + p.executeUpdate());
            }
        }
    }
}
