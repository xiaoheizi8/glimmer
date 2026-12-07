import java.sql.*;

public class QConv {
    public static void main(String[] a) throws Exception {
        try (Connection c = DriverManager.getConnection(a[0], a[1], a[2])) {
            try (ResultSet rs = c.createStatement().executeQuery(
                    "SELECT id, persona_code, channel, updated_at FROM conversation WHERE user_id=2 ORDER BY id DESC LIMIT 5")) {
                while (rs.next()) {
                    System.out.println("conv " + rs.getLong(1) + " " + rs.getString(2) + " " + rs.getString(3) + " " + rs.getObject(4));
                }
            }
            try (ResultSet rs = c.createStatement().executeQuery(
                    "SELECT id, conversation_id, role, created_at FROM message ORDER BY id DESC LIMIT 6")) {
                while (rs.next()) {
                    System.out.println("msg " + rs.getLong(1) + " conv=" + rs.getLong(2) + " " + rs.getString(3) + " " + rs.getObject(4));
                }
            }
        }
    }
}
