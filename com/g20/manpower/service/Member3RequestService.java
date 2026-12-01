package com.g20.manpower.service;

import java.sql.*;
import java.time.LocalDate;
import java.time.LocalDateTime;

public class Member3RequestService {
    private final Connection conn;

    public Member3RequestService(Connection conn) {
        this.conn = conn;
    }

    public void createRequest(String reqNo, String clientNo, String cliRef, LocalDateTime received, 
                              String category, String workDesc, String workSite, int slots, 
                              LocalDate startDt, String reqType, LocalDate endPlan, String projRef, 
                              Integer revDays, LocalDate nextRev, String remarks) throws SQLException {
        
        if (slots <= 0) throw new IllegalArgumentException("Authorized positions (SLOTS) must be positive.");
        if (startDt.isBefore(received.toLocalDate())) throw new IllegalArgumentException("Intended start cannot precede receipt.");

        if ("FixedTerm".equals(reqType)) {
            if (endPlan == null || projRef == null || endPlan.isBefore(startDt)) {
                throw new IllegalArgumentException("FixedTerm requires an end plan (>= start date) and project reference.");
            }
        } else if ("Ongoing".equals(reqType)) {
            if (revDays == null || revDays <= 0 || nextRev == null) {
                throw new IllegalArgumentException("Ongoing requires positive review cycle length and next review date.");
            }
        } else {
            throw new IllegalArgumentException("Invalid Requirement Kind (REQTYPE).");
        }

        boolean oldAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            try (PreparedStatement catPs = conn.prepareStatement("INSERT IGNORE INTO work_categories (category_name) VALUES (?)")) {
                catPs.setString(1, category.trim());
                catPs.executeUpdate();
            }

            String sql = "INSERT INTO requests (req_no, clientno, cliref, received, category_name, workdesc, worksite, " +
                         "slots, startdt, reqstat, reqtype, remarks) " +
                         "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'Open', ?, ?)";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, reqNo.trim());
                ps.setString(2, clientNo.trim());
                ps.setString(3, cliRef.trim());
                ps.setTimestamp(4, Timestamp.valueOf(received));
                ps.setString(5, category.trim());
                ps.setString(6, workDesc.trim());
                ps.setString(7, workSite.trim());
                ps.setInt(8, slots);
                ps.setDate(9, Date.valueOf(startDt));
                ps.setString(10, reqType);
                ps.setString(11, remarks != null ? remarks.trim() : null);
                ps.executeUpdate();
            }

            if ("FixedTerm".equals(reqType)) {
                String subSql = "INSERT INTO fixed_term_requests (req_no, endplan, projref) VALUES (?, ?, ?)";
                try (PreparedStatement ps = conn.prepareStatement(subSql)) {
                    ps.setString(1, reqNo.trim());
                    ps.setDate(2, Date.valueOf(endPlan));
                    ps.setString(3, projRef.trim());
                    ps.executeUpdate();
                }
            } else {
                String subSql = "INSERT INTO ongoing_requests (req_no, revdays, nextrev) VALUES (?, ?, ?)";
                try (PreparedStatement ps = conn.prepareStatement(subSql)) {
                    ps.setString(1, reqNo.trim());
                    ps.setInt(2, revDays);
                    ps.setDate(3, Date.valueOf(nextRev));
                    ps.executeUpdate();
                }
            }
            conn.commit();
        } catch (SQLException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(oldAutoCommit);
        }
    }

    public void updateRequestStatus(String reqNo, String newStatus, String currentStatus) throws SQLException {
        boolean oldAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            String lockSql = "SELECT reqstat FROM requests WHERE req_no = ? FOR UPDATE";
            try (PreparedStatement ps = conn.prepareStatement(lockSql)) {
                ps.setString(1, reqNo);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) throw new IllegalStateException("Request not found.");
                    if (!rs.getString("reqstat").equals(currentStatus)) {
                        throw new IllegalStateException("Stale write detected: Request status was modified by another user.");
                    }
                }
            }

            if ("Closed".equals(newStatus)) {
                String depCheck = "SELECT COUNT(*) AS unresolved FROM deployments WHERE req_no = ? AND depstat IN ('Planned', 'Active')";
                try (PreparedStatement ps = conn.prepareStatement(depCheck)) {
                    ps.setString(1, reqNo);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next() && rs.getInt("unresolved") > 0) {
                            throw new IllegalStateException("Cannot close request: Active or Planned deployments must be resolved first.");
                        }
                    }
                }
            }

            String updateSql = "UPDATE requests SET reqstat = ? WHERE req_no = ?";
            try (PreparedStatement ps = conn.prepareStatement(updateSql)) {
                ps.setString(1, newStatus);
                ps.setString(2, reqNo);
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
    public void deleteRequest(String reqNo, boolean isConfirmed) throws SQLException {
        if (!isConfirmed) throw new IllegalArgumentException("Deletion requires staff confirmation.");
        
        boolean oldAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            String checkDeps = "SELECT COUNT(*) AS cnt FROM deployments WHERE req_no = ?";
            try (PreparedStatement ps = conn.prepareStatement(checkDeps)) {
                ps.setString(1, reqNo);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && rs.getInt("cnt") > 0) throw new IllegalStateException("Cannot delete request: Deployments exist.");
                }
            }
            String checkExts = "SELECT COUNT(*) AS cnt FROM extensions WHERE req_no = ?";
            try (PreparedStatement ps = conn.prepareStatement(checkExts)) {
                ps.setString(1, reqNo);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && rs.getInt("cnt") > 0) throw new IllegalStateException("Cannot delete request: Extensions exist.");
                }
            }

            String deleteSql = "DELETE FROM requests WHERE req_no = ?";
            try (PreparedStatement ps = conn.prepareStatement(deleteSql)) {
                ps.setString(1, reqNo);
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

    public void authorizeExtension(String reqNo, String authRef, LocalDate authDate, LocalDate newEnd, String reason) throws SQLException {
        boolean oldAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            String reqSql = "SELECT r.reqtype, f.endplan FROM requests r " +
                            "LEFT JOIN fixed_term_requests f ON r.req_no = f.req_no " +
                            "WHERE r.req_no = ? FOR UPDATE";
            String reqType;
            LocalDate prevEnd;
            try (PreparedStatement ps = conn.prepareStatement(reqSql)) {
                ps.setString(1, reqNo);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) throw new IllegalStateException("Request not found.");
                    reqType = rs.getString("reqtype");
                    prevEnd = rs.getDate("endplan") != null ? rs.getDate("endplan").toLocalDate() : null;
                }
            }

            if (!"FixedTerm".equals(reqType)) throw new IllegalStateException("Ongoing requirements cannot receive extensions.");
            if (prevEnd == null || authDate.isAfter(prevEnd)) throw new IllegalArgumentException("Authorization must occur no later than the prior end.");
            if (newEnd.compareTo(prevEnd) <= 0) throw new IllegalArgumentException("New authorized end must extend beyond previous end.");

            int extNo = 1;
            String seqSql = "SELECT COALESCE(MAX(ext_no), 0) + 1 AS next_ext FROM extensions WHERE req_no = ?";
            try (PreparedStatement ps = conn.prepareStatement(seqSql)) {
                ps.setString(1, reqNo);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) extNo = rs.getInt("next_ext");
                }
            }

            String insExt = "INSERT INTO extensions (req_no, ext_no, authdate, authref, prevend, newend, reason) VALUES (?, ?, ?, ?, ?, ?, ?)";
            try (PreparedStatement ps = conn.prepareStatement(insExt)) {
                ps.setString(1, reqNo);
                ps.setInt(2, extNo);
                ps.setDate(3, Date.valueOf(authDate));
                ps.setString(4, authRef.trim());
                ps.setDate(5, Date.valueOf(prevEnd));
                ps.setDate(6, Date.valueOf(newEnd));
                ps.setString(7, reason.trim());
                ps.executeUpdate();
            }

            String updReq = "UPDATE fixed_term_requests SET endplan = ? WHERE req_no = ?";
            try (PreparedStatement ps = conn.prepareStatement(updReq)) {
                ps.setDate(1, Date.valueOf(newEnd));
                ps.setString(2, reqNo);
                ps.executeUpdate();
            }
            conn.commit();
        } catch (SQLException | IllegalStateException | IllegalArgumentException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(oldAutoCommit);
        }
    }

    public void deleteExtension(String reqNo, int extNo, boolean isConfirmed) throws SQLException {
        if (!isConfirmed) throw new IllegalArgumentException("Deletion requires confirmation.");
        
        boolean oldAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            String maxExtSql = "SELECT MAX(ext_no) AS last_ext FROM extensions WHERE req_no = ?";
            try (PreparedStatement ps = conn.prepareStatement(maxExtSql)) {
                ps.setString(1, reqNo);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && rs.getInt("last_ext") > extNo) {
                        throw new IllegalStateException("Cannot delete a historical extension in the middle of an authorization chain.");
                    }
                }
            }
            
            String getPrevSql = "SELECT prevend FROM extensions WHERE req_no = ? AND ext_no = ?";
            LocalDate prevEnd = null;
            try (PreparedStatement ps = conn.prepareStatement(getPrevSql)) {
                ps.setString(1, reqNo);
                ps.setInt(2, extNo);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) prevEnd = rs.getDate("prevend").toLocalDate();
                }
            }

            String deleteSql = "DELETE FROM extensions WHERE req_no = ? AND ext_no = ?";
            try (PreparedStatement ps = conn.prepareStatement(deleteSql)) {
                ps.setString(1, reqNo);
                ps.setInt(2, extNo);
                ps.executeUpdate();
            }

            if (prevEnd != null) {
                String updReq = "UPDATE fixed_term_requests SET endplan = ? WHERE req_no = ?";
                try (PreparedStatement ps = conn.prepareStatement(updReq)) {
                    ps.setDate(1, Date.valueOf(prevEnd));
                    ps.setString(2, reqNo);
                    ps.executeUpdate();
                }
            }
            conn.commit();
        } catch (SQLException | IllegalStateException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(oldAutoCommit);
        }
    }

    public void printReport3DeploymentStarts(LocalDate startDate, LocalDate endDate, Integer minGroupCount) throws SQLException {
        String sql = 
            "SELECT c.clientno, c.cliname, r.category_name, d.depstat, " +
            "       COUNT(d.dep_no) AS dep_count, COUNT(DISTINCT d.work_no) AS distinct_workers " +
            "FROM deployments d " +
            "JOIN requests r ON d.req_no = r.req_no JOIN clients c ON r.clientno = c.clientno " +
            "WHERE d.started BETWEEN ? AND ? " +
            "GROUP BY c.clientno, c.cliname, r.category_name, d.depstat " +
            "HAVING (? IS NULL OR COUNT(d.dep_no) >= ?) " +
            "ORDER BY dep_count DESC, c.clientno ASC, r.category_name ASC, d.depstat ASC";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setDate(1, Date.valueOf(startDate));
            ps.setDate(2, Date.valueOf(endDate));
            if (minGroupCount == null) {
                ps.setNull(3, Types.INTEGER);
                ps.setNull(4, Types.INTEGER);
            } else {
                ps.setInt(3, minGroupCount);
                ps.setInt(4, minGroupCount);
            }
            try (ResultSet rs = ps.executeQuery()) {
                System.out.printf("%-10s | %-30s | %-15s | %-10s | %-5s | %-8s%n", 
                    "CLIENTNO", "CLIENT NAME", "CATEGORY", "STATUS", "DEPS", "WORKERS");
                while (rs.next()) {
                    System.out.printf("%-10s | %-30s | %-15s | %-10s | %-5d | %-8d%n",
                        rs.getString("clientno"), rs.getString("cliname"), rs.getString("category_name"), 
                        rs.getString("depstat"), rs.getInt("dep_count"), rs.getInt("distinct_workers"));
                }
            }
        }
    }
}
