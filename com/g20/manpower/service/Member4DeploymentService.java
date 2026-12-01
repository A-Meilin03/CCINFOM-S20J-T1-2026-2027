package com.g20.manpower.service;

import java.sql.*;
import java.time.LocalDate;

public class Member4DeploymentService {
    private final Connection conn;

    public Member4DeploymentService(Connection conn) {
        this.conn = conn;
    }

    public void createDeployment(String depNo, String workNo, String reqNo, LocalDate assigned, 
                                 LocalDate planFrom, LocalDate planTo) throws SQLException {
        boolean oldAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            String reqSql = "SELECT r.slots, r.startdt, r.reqtype, f.endplan FROM requests r " +
                            "LEFT JOIN fixed_term_requests f ON r.req_no = f.req_no " +
                            "WHERE r.req_no = ? FOR UPDATE";
            int allowedSlots;
            String reqType;
            LocalDate reqStart, reqEnd;
            try (PreparedStatement ps = conn.prepareStatement(reqSql)) {
                ps.setString(1, reqNo);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) throw new IllegalStateException("Request not found.");
                    allowedSlots = rs.getInt("slots");
                    reqType = rs.getString("reqtype");
                    reqStart = rs.getDate("startdt").toLocalDate();
                    reqEnd = rs.getDate("endplan") != null ? rs.getDate("endplan").toLocalDate() : null;
                }
            }

            if (planFrom.isBefore(reqStart) || planFrom.isBefore(assigned)) {
                throw new IllegalArgumentException("Planned start cannot precede assignment or requirement start.");
            }
            if ("FixedTerm".equals(reqType)) {
                if (planTo == null) throw new IllegalArgumentException("Planned end required for fixed-term assignments.");
                if (reqEnd != null && planTo.isAfter(reqEnd)) throw new IllegalArgumentException("Planned end cannot exceed authorized requirement end.");
            }

            String slotSql = "SELECT COUNT(*) AS active_slots FROM deployments WHERE req_no = ? AND depstat IN ('Planned', 'Active')";
            try (PreparedStatement ps = conn.prepareStatement(slotSql)) {
                ps.setString(1, reqNo);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && rs.getInt("active_slots") >= allowedSlots) {
                        throw new IllegalStateException("Simultaneous assignments limit reached (SLOTS).");
                    }
                }
            }

            String workerSql = "SELECT COUNT(*) AS overlaps FROM deployments WHERE work_no = ? AND depstat IN ('Planned', 'Active') " +
                               "AND (ended IS NULL OR ended >= ?)";
            try (PreparedStatement ps = conn.prepareStatement(workerSql)) {
                ps.setString(1, workNo);
                ps.setDate(2, Date.valueOf(planFrom));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && rs.getInt("overlaps") > 0) throw new IllegalStateException("Worker has overlapping deployment commitments.");
                }
            }

            String insSql = "INSERT INTO deployments (dep_no, work_no, req_no, assigned, planfrom, planto, depstat) VALUES (?, ?, ?, ?, ?, ?, 'Planned')";
            try (PreparedStatement ps = conn.prepareStatement(insSql)) {
                ps.setString(1, depNo.trim());
                ps.setString(2, workNo.trim());
                ps.setString(3, reqNo.trim());
                ps.setDate(4, Date.valueOf(assigned));
                ps.setDate(5, Date.valueOf(planFrom));
                ps.setDate(6, planTo != null ? Date.valueOf(planTo) : null);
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

    public void updateDeploymentDates(String depNo, LocalDate actualStart, LocalDate actualEnd, String currentStatus) throws SQLException {
        boolean oldAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            String lockSql = "SELECT depstat FROM deployments WHERE dep_no = ? FOR UPDATE";
            try (PreparedStatement ps = conn.prepareStatement(lockSql)) {
                ps.setString(1, depNo);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) throw new IllegalStateException("Deployment not found.");
                    if (!rs.getString("depstat").equals(currentStatus)) {
                        throw new IllegalStateException("Stale write detected on deployment state.");
                    }
                }
            }

            String checkAtt = "SELECT MIN(workdate) AS first_work, MAX(workdate) AS last_work FROM attendance WHERE dep_no = ?";
            try (PreparedStatement ps = conn.prepareStatement(checkAtt)) {
                ps.setString(1, depNo);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && rs.getDate("first_work") != null) {
                        LocalDate firstWork = rs.getDate("first_work").toLocalDate();
                        LocalDate lastWork = rs.getDate("last_work").toLocalDate();
                        
                        if (actualStart != null && firstWork.isBefore(actualStart)) {
                            throw new IllegalStateException("Cannot shift start date later than the earliest recorded attendance (" + firstWork + ").");
                        }
                        if (actualEnd != null && lastWork.isAfter(actualEnd)) {
                            throw new IllegalStateException("Cannot shift end date earlier than the latest recorded attendance (" + lastWork + ").");
                        }
                    }
                }
            }

            String newStatus = (actualEnd != null) ? "Ended" : (actualStart != null ? "Active" : "Planned");
            
            String updateSql = "UPDATE deployments SET started = ?, ended = ?, depstat = ? WHERE dep_no = ?";
            try (PreparedStatement ps = conn.prepareStatement(updateSql)) {
                ps.setDate(1, actualStart != null ? Date.valueOf(actualStart) : null);
                ps.setDate(2, actualEnd != null ? Date.valueOf(actualEnd) : null);
                ps.setString(3, newStatus);
                ps.setString(4, depNo);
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

    public void deleteDeployment(String depNo, boolean isConfirmed) throws SQLException {
        if (!isConfirmed) throw new IllegalArgumentException("Deletion requires staff confirmation.");
        
        boolean oldAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            String checkSql = "SELECT depstat, (SELECT COUNT(*) FROM attendance WHERE dep_no = ?) AS att_cnt FROM deployments WHERE dep_no = ? FOR UPDATE";
            try (PreparedStatement ps = conn.prepareStatement(checkSql)) {
                ps.setString(1, depNo);
                ps.setString(2, depNo);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) throw new IllegalStateException("Deployment not found.");
                    if (!"Planned".equals(rs.getString("depstat"))) {
                        throw new IllegalStateException("Cannot delete a deployment that has already started (must be Planned).");
                    }
                    if (rs.getInt("att_cnt") > 0) {
                        throw new IllegalStateException("Cannot delete deployment: Attendance records exist.");
                    }
                }
            }

            String deleteSql = "DELETE FROM deployments WHERE dep_no = ?";
            try (PreparedStatement ps = conn.prepareStatement(deleteSql)) {
                ps.setString(1, depNo);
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
    public void recordDailyAttendance(String depNo, LocalDate workDate, String attStat, double hours, String recordBy, String remarks) throws SQLException {
        String depSql = "SELECT started, ended, depstat FROM deployments WHERE dep_no = ?";
        try (PreparedStatement ps = conn.prepareStatement(depSql)) {
            ps.setString(1, depNo);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new IllegalArgumentException("Deployment reference not found.");
                String status = rs.getString("depstat");
                if ("Planned".equals(status) || "Cancelled".equals(status)) {
                    throw new IllegalStateException("Cannot record attendance for Planned or Cancelled records.");
                }
                LocalDate started = rs.getDate("started").toLocalDate();
                Date endedSqlDate = rs.getDate("ended");
                if (workDate.isBefore(started) || (endedSqlDate != null && workDate.isAfter(endedSqlDate.toLocalDate()))) {
                    throw new IllegalArgumentException("Work date must fall strictly within the actual deployment start and end bounds.");
                }
            }
        }

        if (("Absent".equals(attStat) || "Leave".equals(attStat)) && hours != 0.0) throw new IllegalArgumentException("Hours must be 0 for absence/leave.");
        if ("Present".equals(attStat) && hours <= 0.0) throw new IllegalArgumentException("Hours must be positive for present work.");
        if (LocalDate.now().isBefore(workDate)) throw new IllegalArgumentException("Actual attendance cannot be future-dated.");

        String insSql = "INSERT INTO attendance (dep_no, workdate, attstat, hours, recorddt, recordby, remarks) VALUES (?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(insSql)) {
            ps.setString(1, depNo);
            ps.setDate(2, Date.valueOf(workDate));
            ps.setString(3, attStat);
            ps.setDouble(4, hours);
            ps.setDate(5, Date.valueOf(LocalDate.now())); 
            ps.setString(6, recordBy.trim());
            ps.setString(7, remarks != null ? remarks.trim() : null);
            ps.executeUpdate();
        }
    }

    public void updateAttendance(String depNo, LocalDate workDate, String newAttStat, double newHours, String remarks) throws SQLException {
        if (("Absent".equals(newAttStat) || "Leave".equals(newAttStat)) && newHours != 0.0) throw new IllegalArgumentException("Hours must be 0 for absence/leave.");
        if ("Present".equals(newAttStat) && newHours <= 0.0) throw new IllegalArgumentException("Hours must be positive for present work.");

        String updateSql = "UPDATE attendance SET attstat = ?, hours = ?, remarks = ? WHERE dep_no = ? AND workdate = ?";
        try (PreparedStatement ps = conn.prepareStatement(updateSql)) {
            ps.setString(1, newAttStat);
            ps.setDouble(2, newHours);
            ps.setString(3, remarks != null ? remarks.trim() : null);
            ps.setString(4, depNo);
            ps.setDate(5, Date.valueOf(workDate));
            int affected = ps.executeUpdate();
            if (affected == 0) throw new IllegalStateException("Attendance record not found for update.");
        }
    }

    public void deleteAttendance(String depNo, LocalDate workDate, boolean isConfirmed) throws SQLException {
        if (!isConfirmed) throw new IllegalArgumentException("Deletion requires staff confirmation.");
        
        String deleteSql = "DELETE FROM attendance WHERE dep_no = ? AND workdate = ?";
        try (PreparedStatement ps = conn.prepareStatement(deleteSql)) {
            ps.setString(1, depNo);
            ps.setDate(2, Date.valueOf(workDate));
            int affected = ps.executeUpdate();
            if (affected == 0) throw new IllegalStateException("Attendance record not found for deletion.");
        }
    }

    public void printReport4RecordedAttendance(LocalDate startDate, LocalDate endDate, Integer minEntries, Double minHours) throws SQLException {
        String sql = 
            "SELECT c.clientno, c.cliname, a.attstat, " +
            "       COUNT(a.workdate) AS entry_count, COUNT(DISTINCT d.work_no) AS distinct_workers, SUM(a.hours) AS total_hours " +
            "FROM attendance a JOIN deployments d ON a.dep_no = d.dep_no JOIN requests r ON d.req_no = r.req_no JOIN clients c ON r.clientno = c.clientno " +
            "WHERE a.workdate BETWEEN ? AND ? " +
            "GROUP BY c.clientno, c.cliname, a.attstat " +
            "HAVING (? IS NULL OR COUNT(a.workdate) >= ?) AND (? IS NULL OR SUM(a.hours) >= ?) " +
            "ORDER BY total_hours DESC, c.clientno ASC, a.attstat ASC";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setDate(1, Date.valueOf(startDate));
            ps.setDate(2, Date.valueOf(endDate));
            if (minEntries == null) {
                ps.setNull(3, Types.INTEGER); ps.setNull(4, Types.INTEGER);
            } else {
                ps.setInt(3, minEntries); ps.setInt(4, minEntries);
            }
            if (minHours == null) {
                ps.setNull(5, Types.DOUBLE); ps.setNull(6, Types.DOUBLE);
            } else {
                ps.setDouble(5, minHours); ps.setDouble(6, minHours);
            }

            try (ResultSet rs = ps.executeQuery()) {
                System.out.printf("%-10s | %-30s | %-10s | %-8s | %-8s | %-10s%n", 
                    "CLIENTNO", "CLIENT NAME", "STATE", "ENTRIES", "WORKERS", "TOTAL HRS");
                while (rs.next()) {
                    System.out.printf("%-10s | %-30s | %-10s | %-8d | %-8d | %-10.2f%n",
                        rs.getString("clientno"), rs.getString("cliname"), rs.getString("attstat"), 
                        rs.getInt("entry_count"), rs.getInt("distinct_workers"), rs.getDouble("total_hours"));
                }
            }
        }
    }
}
