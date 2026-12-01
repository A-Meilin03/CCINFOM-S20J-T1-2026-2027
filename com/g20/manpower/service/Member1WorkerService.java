package com.g20.manpower.service;

import java.sql.*;
import java.time.LocalDate;
import java.util.Objects;

public class Member1WorkerService {
    private final Connection conn;

    public Member1WorkerService(Connection conn) {
        this.conn = conn;
    }

    public boolean checkPotentialDuplicates(String lastName, String firstName) throws SQLException {
        String sql = "SELECT COUNT(*) AS cnt FROM workers WHERE LOWER(lastname) = LOWER(?) AND LOWER(frstname) = LOWER(?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, lastName.trim());
            ps.setString(2, firstName.trim());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt("cnt") > 0;
            }
        }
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

    private void ensureCategoryExists(String categoryName) throws SQLException {
        String sql = "INSERT IGNORE INTO work_categories (category_name) VALUES (?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, categoryName.trim());
            ps.executeUpdate();
        }
    }

    public void createWorker(String workNo, String lastName, String firstName, String address, 
                             String brgyCode, String brgyName, String cityCode, String cityName, 
                             String phone, String category, LocalDate regDate) throws SQLException {
        int locId = resolveOrCreateLocality(brgyCode, brgyName, cityCode, cityName);
        ensureCategoryExists(category);

        String sql = "INSERT INTO workers (work_no, lastname, frstname, address, loc_id, phone, category_name, workstat, regdate) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?, 'Available', ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, workNo.trim());
            ps.setString(2, lastName.trim());
            ps.setString(3, firstName.trim());
            ps.setString(4, address.trim());
            ps.setInt(5, locId);
            if (phone == null || phone.trim().isEmpty()) {
                ps.setNull(6, Types.VARCHAR);
            } else {
                ps.setString(6, phone.trim());
            }
            ps.setString(7, category.trim());
            ps.setDate(8, Date.valueOf(regDate));
            ps.executeUpdate();
        }
    }

    public void updateWorker(String workNo, String newCategory, String newWorkstat, String originalCategory, String originalWorkstat) throws SQLException {
        boolean oldAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            String lockSql = "SELECT category_name, workstat FROM workers WHERE work_no = ? FOR UPDATE";
            try (PreparedStatement ps = conn.prepareStatement(lockSql)) {
                ps.setString(1, workNo);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) throw new IllegalStateException("Worker " + workNo + " not found.");
                    if (!Objects.equals(rs.getString("category_name"), originalCategory) || 
                        !Objects.equals(rs.getString("workstat"), originalWorkstat)) {
                        throw new IllegalStateException("Stale write detected: Worker record was modified by another user. Reload and try again.");
                    }
                }
            }

            ensureCategoryExists(newCategory);
            String updSql = "UPDATE workers SET category_name = ?, workstat = ? WHERE work_no = ?";
            try (PreparedStatement ps = conn.prepareStatement(updSql)) {
                ps.setString(1, newCategory.trim());
                ps.setString(2, newWorkstat);
                ps.setString(3, workNo);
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

    public void deleteWorker(String workNo, boolean isConfirmed) throws SQLException {
        if (!isConfirmed) throw new IllegalArgumentException("Deletion requires staff confirmation.");
        
        boolean oldAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            String checkSql = "SELECT COUNT(*) AS cnt FROM deployments WHERE work_no = ?";
            try (PreparedStatement ps = conn.prepareStatement(checkSql)) {
                ps.setString(1, workNo);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && rs.getInt("cnt") > 0) {
                        throw new IllegalStateException("Cannot delete worker: Retained deployment history exists.");
                    }
                }
            }

            String delSql = "DELETE FROM workers WHERE work_no = ?";
            try (PreparedStatement ps = conn.prepareStatement(delSql)) {
                ps.setString(1, workNo);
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

    public void printReport1WorkerParticipation(LocalDate startDate, LocalDate endDate, Integer minDeployments) throws SQLException {
        String sql = 
            "SELECT w.work_no, w.lastname, w.frstname, w.category_name, w.workstat, " +
            "       COUNT(d.dep_no) AS dep_count, " +
            "       COUNT(DISTINCT d.req_no) AS distinct_req_count, " +
            "       MIN(d.started) AS earliest_start, " +
            "       MAX(d.started) AS latest_start " +
            "FROM workers w " +
            "LEFT JOIN deployments d ON w.work_no = d.work_no " +
            "     AND d.started BETWEEN ? AND ? " +
            "     AND d.depstat IN ('Active', 'Ended') " +
            "GROUP BY w.work_no, w.lastname, w.frstname, w.category_name, w.workstat " +
            "HAVING (? IS NULL OR COUNT(d.dep_no) >= ?) " +
            "ORDER BY dep_count DESC, w.work_no ASC";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setDate(1, Date.valueOf(startDate));
            ps.setDate(2, Date.valueOf(endDate));
            if (minDeployments == null) {
                ps.setNull(3, Types.INTEGER);
                ps.setNull(4, Types.INTEGER);
            } else {
                ps.setInt(3, minDeployments);
                ps.setInt(4, minDeployments);
            }
            try (ResultSet rs = ps.executeQuery()) {
                System.out.println("REPORT 1: WORKER DEPLOYMENT PARTICIPATION | MEMBER 1");
                System.out.printf("Period: %s to %s | Minimum Deployments: %s%n", startDate, endDate, minDeployments == null ? "None" : minDeployments);
                System.out.println("-".repeat(95));
                System.out.printf("%-10s | %-25s | %-15s | %-12s | %-5s | %-5s | %-10s%n", 
                    "WORK_NO", "NAME", "CATEGORY", "STATUS", "DEPS", "REQS", "FIRST START");
                while (rs.next()) {
                    System.out.printf("%-10s | %-25s | %-15s | %-12s | %-5d | %-5d | %-10s%n",
                        rs.getString("work_no"),
                        rs.getString("lastname") + ", " + rs.getString("frstname"),
                        rs.getString("category_name"), rs.getString("workstat"),
                        rs.getInt("dep_count"), rs.getInt("distinct_req_count"),
                        rs.getDate("earliest_start"));
                }
            }
        }
    }
}
