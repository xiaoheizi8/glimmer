import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;

/**
 * 一次性 SQL 助手（查询或幂等 DDL）：java -cp <pg.jar> tools/Query.java <jdbcUrl> <user> <pass> <sql|file.sql>
 * 第 4 参若是已存在的文件则按 UTF-8 读入（绕开 cmd GBK 参数乱码）；文件内语句逐条执行（分号分割，忽略 -- 注释行）。
 */
public class Query {
    public static void main(String[] args) throws Exception {
        String sql;
        java.nio.file.Path f = null;
        try {
            f = Path.of(args[3]);   // SQL 串可能含非法路径字符（如 *），视为行内语句
        } catch (java.nio.file.InvalidPathException ignored) {
        }
        if (f != null && Files.isRegularFile(f)) {
            StringBuilder sb = new StringBuilder();
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                if (line.trim().startsWith("--")) continue;
                sb.append(line).append('\n');
            }
            sql = sb.toString();
        } else {
            sql = args[3];
        }
        try (Connection c = DriverManager.getConnection(args[0], args[1], args[2]);
             Statement s = c.createStatement()) {
            String[] stmts = sql.split(";\\s*(?:\n|$)");
            int n = 0;
            for (String st : stmts) {
                if (st.isBlank()) continue;
                boolean hasRs = s.execute(st);
                if (!hasRs) { n++; continue; }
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
            if (n > 0) System.out.println("OK (" + n + " statements)");
        }
    }
}
