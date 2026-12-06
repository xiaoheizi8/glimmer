import java.sql.*;

/** 一次性 SQL 助手（查询或幂等 DDL）：java -cp <pg.jar> tools/Query.java <jdbcUrl> <user> <pass> <sql> */
public class Query {
    public static void main(String[] a) throws Exception {
        try (Connection c = DriverManager.getConnection(a[0], a[1], a[2]);
             Statement s = c.createStatement()) {
            boolean hasRs = s.execute(a[3]);
            if (!hasRs) { System.out.println("OK (no result set)"); return; }
            try (ResultSet rs = s.getResultSet()) {
                var md = rs.getMetaData();
                StringBuilder h = new StringBuilder();
                for (int i = 1; i <= md.getColumnCount(); i++) h.append(md.getColumnName(i)).append('\t');
                System.out.println(h);
                while (rs.next()) {
                    StringBuilder r = new StringBuilder();
                    for (int i = 1; i <= md.getColumnCount(); i++) r.append(rs.getString(i)).append('\t');
                    System.out.println(r);
                }
            }
        }
    }
}
