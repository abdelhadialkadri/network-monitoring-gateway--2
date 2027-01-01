// Live proof for FR-11 (history index on measurement(device_id, measured_at)).
// Run from monitoring-service/ while the service is running:
//   java -cp "%USERPROFILE%\.m2\repository\com\h2database\h2\2.3.232\h2-2.3.232.jar" ..\VerifyIndex.java
import java.sql.*;

public class VerifyIndex {
    public static void main(String[] args) throws Exception {
        try (Connection c = DriverManager.getConnection(
                "jdbc:h2:file:./data/netwatch;AUTO_SERVER=TRUE", "sa", "")) {
            System.out.println("Indexes on MEASUREMENT:");
            try (Statement s = c.createStatement();
                 ResultSet rs = s.executeQuery(
                    "SELECT INDEX_NAME, COLUMN_NAME, ORDERING_SPECIFICATION " +
                    "FROM INFORMATION_SCHEMA.INDEX_COLUMNS " +
                    "WHERE TABLE_NAME = 'MEASUREMENT' ORDER BY INDEX_NAME, ORDINAL_POSITION")) {
                while (rs.next()) {
                    System.out.println("  " + rs.getString(1) + " (" + rs.getString(2) + ", " + rs.getString(3) + ")");
                }
            }
            System.out.println("\nEXPLAIN history query (device + time range + newest first):");
            try (Statement s = c.createStatement();
                 ResultSet rs = s.executeQuery("EXPLAIN SELECT * FROM measurement " +
                    "WHERE device_id = 'NODE-001' AND measured_at BETWEEN TIMESTAMP '2020-01-01 00:00:00' " +
                    "AND TIMESTAMP '2030-01-01 00:00:00' ORDER BY measured_at DESC, id DESC LIMIT 100")) {
                while (rs.next()) {
                    System.out.println(rs.getString(1));
                }
            }
        }
    }
}
