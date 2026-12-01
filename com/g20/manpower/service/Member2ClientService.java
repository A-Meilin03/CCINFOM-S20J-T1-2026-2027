package com.g20.manpower.service;

import java.sql.*;
import java.time.LocalDateTime;
import java.util.Objects;

public class Member2ClientService {
    private final Connection conn;

    public Member2ClientService(Connection conn) {
        this.conn = conn;
    }

    private int resolveOrCreateLocality(String brgyCode, String brgyName, String cityCode, String cityName) throws SQLException {
        String selSql = "SELECT loc_id FROM localities WHERE brgycode = ? AND citycode = ?";
        try (PreparedStatement ps = conn.prepareStatement(selSql)) {
            ps.setString(1, brgyCode.trim());
            ps.setString(2, cityCode.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt("loc_id");
            }
        }
        String insSql = "INSERT INTO localities (brgycode, brgyname, citycode, cityname) VALUES (?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(insSql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, brgyCode.trim());
            ps.setString(2, brgyName.trim());
            ps.setString(3, cityCode.trim());
            ps.setString(4, cityName.trim());
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (rs.next()) return rs.getInt(1);
            }
        }
        throw new SQLException("Failed to resolve locality ID.");
    }

    public void createClient(String clientNo, String cliName, String address, 
                             String brgyCode, String brgyName, String cityCode, String cityName, 
                             String contact, String phone, Date regDate) throws SQLException {
        int locId = resolveOrCreateLocality(brgyCode, brgyName, cityCode, cityName);
        
        String sql = "INSERT INTO clients (clientno, cliname, address, loc_id, contact, phone, regdate, clistat) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?, 'Active')";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, clientNo.trim());
            ps.setString(2, cliName.trim());
            ps.setString(3, address.trim());
            ps.setInt(4, locId);
            ps.setString(5, contact.trim());
            if (phone == null || phone.trim().isEmpty()) {
                ps.setNull(6, Types.VARCHAR);
            } else {
                ps.setString(6, phone.trim());
            }
            ps.setDate(7, regDate);
            ps.executeUpdate();
        }
    }

    public void updateClientLocality(String clientNo, String newAddress, String newBrgyCode, String newBrgyName, 
                                     String newCityCode, String newCityName, String origAddress) throws SQLException {
        boolean oldAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            String lockSql = "SELECT address FROM clients WHERE clientno = ? FOR UPDATE";
            try (PreparedStatement ps = conn.prepareStatement(lockSql)) {
                ps.setString(1, clientNo);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) throw new IllegalStateException("Client not found.");
                    if (!Objects.equals(rs.getString("address"), origAddress)) {
                        throw new IllegalStateException("Stale write detected on Client address. Reload and retry.");
                    }
                }
            }

            int newLocId = resolveOrCreateLocality(newBrgyCode, newBrgyName, newCityCode, newCityName);
            String updSql = "UPDATE clients SET address = ?, loc_id = ? WHERE clientno = ?";
            try (PreparedStatement ps = conn.prepareStatement(updSql)) {
                ps.setString(1, newAddress);
                ps.setInt(2, newLocId);
                ps.setString(3, clientNo);
                ps.executeUpdate();
            }
            conn.commit();
        } catch (SQLException | IllegalStateException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(oldAutoCommit);
        }
    }

    public void deleteClient(String clientNo, boolean isConfirmed) throws SQLException {
        if (!isConfirmed) throw new IllegalArgumentException("Staff confirmation required to delete an establishment.");

        boolean oldAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            String checkSql = "SELECT COUNT(*) AS req_cnt FROM requests WHERE clientno = ?";
            try (PreparedStatement ps = conn.prepareStatement(checkSql)) {
                ps.setString(1, clientNo);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && rs.getInt("req_cnt") > 0) {
                        throw new IllegalStateException("Cannot delete client: Historical requests exist. Use Inactive state instead.");
                    }
                }
            }

            String delSql = "DELETE FROM clients WHERE clientno = ?";
            try (PreparedStatement ps = conn.prepareStatement(delSql)) {
                ps.setString(1, clientNo);
                ps.executeUpdate();
            }
            conn.commit();
        } catch (SQLException | IllegalStateException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(oldAutoCommit);
        }
    }

    public void printReport2ClientActivity(LocalDateTime startTimestamp, LocalDateTime endTimestamp, Integer minRequests) throws SQLException {
        String sql = 
            "SELECT c.clientno, c.cliname, l.cityname, c.clistat, " +
            "       COUNT(r.req_no) AS req_count, " +
            "       MIN(r.received) AS first_receipt, " +
            "       MAX(r.received) AS last_receipt " +
            "FROM clients c " +
            "JOIN localities l ON c.loc_id = l.loc_id " +
            "LEFT JOIN requests r ON c.clientno = r.clientno " +
            "     AND r.received >= ? AND r.received < ? " +
            "GROUP BY c.clientno, c.cliname, l.cityname, c.clistat " +
            "HAVING (? IS NULL OR COUNT(r.req_no) >= ?) " +
            "ORDER BY req_count DESC, c.clientno ASC";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(startTimestamp));
            ps.setTimestamp(2, Timestamp.valueOf(endTimestamp));
            if (minRequests == null) {
                ps.setNull(3, Types.INTEGER);
                ps.setNull(4, Types.INTEGER);
            } else {
                ps.setInt(3, minRequests);
                ps.setInt(4, minRequests);
            }
            try (ResultSet rs = ps.executeQuery()) {
                System.out.println("REPORT 2: CLIENT MANPOWER REQUEST ACTIVITY | MEMBER 2");
                System.out.printf("Period: %s to %s (Exclusive boundary)%n", startTimestamp, endTimestamp);
                System.out.println("-".repeat(110));
                System.out.printf("%-10s | %-25s | %-15s | %-8s | %-5s | %-19s | %-19s%n", 
                    "CLIENTNO", "CLIENT NAME", "CITY", "STATUS", "REQS", "FIRST RECEIPT", "LAST RECEIPT");
                
                boolean hasResults = false;
                while (rs.next()) {
                    hasResults = true;
                    System.out.printf("%-10s | %-25s | %-15s | %-8s | %-5d | %-19s | %-19s%n",
                        rs.getString("clientno"), 
                        rs.getString("cliname"),
                        rs.getString("cityname"), 
                        rs.getString("clistat"),
                        rs.getInt("req_count"), 
                        rs.getTimestamp("first_receipt"), 
                        rs.getTimestamp("last_receipt"));
                }
                if (!hasResults) {
                    System.out.println("No client request activity matches the selected criteria and threshold.");
                }
            }
        }
    }
}
