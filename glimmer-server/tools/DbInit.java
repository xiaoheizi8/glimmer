/**
 * 微光 · 数据库初始化工具（一次性/幂等）
 * 用法（JDK 21 单文件直跑，classpath 挂 PG 驱动）：
 *   java -cp <postgresql.jar> tools/DbInit.java <host> <db> <user> <password> <schema.sql路径>
 * 行为：
 *   1) 连 postgres 库，库不存在则 CREATE DATABASE <db> OWNER <user>（已存在则跳过）
 *   2) 连目标库，按行去注释、以 ';' 切分执行 schema 脚本（全幂等语句）
 *   3) 校验：pgvector 扩展、public 表清单、PG 版本
 * 退出码：0 成功；1 有语句失败（逐条打印）。
 */
import java.nio.file.*;
import java.sql.*;
import java.util.*;

public class DbInit {
    public static void main(String[] args) throws Exception {
        if (args.length < 5) {
            System.out.println("用法: java -cp pg.jar tools/DbInit.java <host> <db> <user> <pass> <schemaFile>");
            System.exit(2);
        }
        String host = args[0], db = args[1], user = args[2], pass = args[3], file = args[4];

        // 1) 建库（幂等）
        String adminUrl = "jdbc:postgresql://" + host + "/postgres?connectTimeout=15";
        try (Connection c = DriverManager.getConnection(adminUrl, user, pass);
             Statement s = c.createStatement()) {
            try {
                s.executeUpdate("CREATE DATABASE " + db + " OWNER " + user);
                System.out.println("[db] created: " + db);
            } catch (SQLException e) {
                if (e.getMessage() != null && e.getMessage().contains("already exists"))
                    System.out.println("[db] exists, skip: " + db);
                else throw e;
            }
        }

        // 2) 执行 schema
        String url = "jdbc:postgresql://" + host + "/" + db + "?connectTimeout=15&socketTimeout=120";
        List<String> stmts = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String line : Files.readAllLines(Path.of(file))) {
            int cmt = line.indexOf("--");
            if (cmt >= 0) line = line.substring(0, cmt);
            cur.append(line).append('\n');
            if (line.trim().endsWith(";")) {
                String sql = cur.toString().trim();
                if (!sql.equals(";")) stmts.add(sql);
                cur.setLength(0);
            }
        }
        int ok = 0, fail = 0;
        try (Connection c = DriverManager.getConnection(url, user, pass);
             Statement s = c.createStatement()) {
            for (String sql : stmts) {
                try { s.execute(sql); ok++; }
                catch (SQLException e) {
                    fail++;
                    String head = sql.replaceAll("\\s+", " ");
                    System.out.println("[FAIL] " + head.substring(0, Math.min(90, head.length())) + "  <- " + e.getMessage());
                }
            }
            // 3) 校验
            System.out.println("[stmts] ok=" + ok + " fail=" + fail);
            dump(s, "select extname from pg_extension order by 1", "extensions");
            dump(s, "select count(*) tables from information_schema.tables where table_schema='public' and table_name not like 'pg_%'", "public-table-count");
            dump(s, "select version()", "server-version");
            dump(s, "select indexname from pg_indexes where schemaname='public' and indexname like 'idx_memory%' order by 1", "vector-indexes");
        }
        System.exit(fail == 0 ? 0 : 1);
    }

    static void dump(Statement s, String q, String label) throws SQLException {
        try (ResultSet r = s.executeQuery(q)) {
            StringBuilder sb = new StringBuilder();
            while (r.next()) sb.append(r.getString(1)).append(" | ");
            System.out.println("[" + label + "] " + sb);
        }
    }
}
