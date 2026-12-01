import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Scanner;
import java.util.Set;
import com.g20.manpower.service.*;

public class ManpowerCLI {

    private static final Set<String> AUTHORIZED_STAFF = Set.of("ADMIN-01", "COORD-WKR", "COORD-CLI", "COORD-REQ", "COORD-DEP");
    private final Connection connection;
    private final Scanner scanner;
    private String currentStaffId;

    private final Member1WorkerService member1Service;
    private final Member2ClientService member2Service;
    private final Member3RequestService member3Service;
    private final Member4DeploymentService member4Service;

    public ManpowerCLI(Connection connection, Scanner scanner) {
        this.connection = connection;
        this.scanner = scanner;
        this.member1Service = new Member1WorkerService(connection);
        this.member2Service = new Member2ClientService(connection);
        this.member3Service = new Member3RequestService(connection);
        this.member4Service = new Member4DeploymentService(connection);
    }

    public void start() {
        System.out.println("=== MANPOWER & EMPLOYMENT DISTRIBUTION SYSTEM ===");
        if (!authenticate()) {
            System.out.println("Access Denied. Exiting application.");
            return;
        }

        boolean running = true;
        while (running) {
            System.out.println("\n--- MAIN MENU ---");
            System.out.println("[1] Report 1: Worker Deployment Participation");
            System.out.println("[2] Report 2: Client Manpower Request Activity");
            System.out.println("[3] Report 3: Deployment Starts by Client");
            System.out.println("[4] Report 4: Recorded Attendance and Hours");
            System.out.println("[0] Exit");
            System.out.print("Select Option: ");
            
            String choice = scanner.nextLine().trim();
            try {
                switch (choice) {
                    case "1" -> executeReport1();
                    case "2" -> executeReport2();
                    case "3" -> executeReport3();
                    case "4" -> executeReport4();
                    case "0" -> {
                        running = false;
                        System.out.println("Logging out...");
                    }
                    default -> System.out.println("Invalid selection.");
                }
            } catch (Exception e) {
                System.out.println("ERROR: " + e.getMessage());
            }
        }
    }

    private boolean authenticate() {
        System.out.print("Enter Staff ID for Authorized Access (e.g., ADMIN-01): ");
        String input = scanner.nextLine().trim().toUpperCase();
        if (AUTHORIZED_STAFF.contains(input)) {
            this.currentStaffId = input;
            System.out.println("Authentication successful.");
            return true;
        }
        return false;
    }

    // --- REPORT PROMPTS ---

    private void executeReport1() throws SQLException {
        System.out.println("\n-- Report 1 Configuration --");
        LocalDate start = promptDate("Enter Start Date (YYYY-MM-DD): ");
        LocalDate end = promptDate("Enter End Date (YYYY-MM-DD): ");
        Integer minDeps = promptInteger("Minimum deployment count (Leave blank for 0): ");
        member1Service.printReport1WorkerParticipation(start, end, minDeps);
    }

    private void executeReport2() throws SQLException {
        System.out.println("\n-- Report 2 Configuration --");
        LocalDateTime start = promptDateTime("Enter Start Timestamp (YYYY-MM-DD HH:MM:SS): ");
        LocalDateTime end = promptDateTime("Enter End Timestamp (YYYY-MM-DD HH:MM:SS): ");
        Integer minReqs = promptInteger("Minimum request count (Leave blank for 0): ");
        member2Service.printReport2ClientActivity(start, end, minReqs);
    }

    private void executeReport3() throws SQLException {
        System.out.println("\n-- Report 3 Configuration --");
        LocalDate start = promptDate("Enter Actual Start Date (YYYY-MM-DD): ");
        LocalDate end = promptDate("Enter Actual End Date (YYYY-MM-DD): ");
        Integer minGroup = promptInteger("Minimum group count (Leave blank for 0): ");
        member3Service.printReport3DeploymentStarts(start, end, minGroup);
    }

    private void executeReport4() throws SQLException {
        System.out.println("\n-- Report 4 Configuration --");
        LocalDate start = promptDate("Enter Work Start Date (YYYY-MM-DD): ");
        LocalDate end = promptDate("Enter Work End Date (YYYY-MM-DD): ");
        Integer minEntries = promptInteger("Minimum entry count (Leave blank for 0): ");
        Double minHours = promptDouble("Minimum group hours (Leave blank for 0): ");
        member4Service.printReport4RecordedAttendance(start, end, minEntries, minHours);
    }

    // --- INPUT HELPERS ---

    private LocalDate promptDate(String prompt) {
        while (true) {
            System.out.print(prompt);
            try {
                return LocalDate.parse(scanner.nextLine().trim());
            } catch (DateTimeParseException e) {
                System.out.println("Invalid format. Use YYYY-MM-DD.");
            }
        }
    }

    private LocalDateTime promptDateTime(String prompt) {
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        while (true) {
            System.out.print(prompt);
            try {
                return LocalDateTime.parse(scanner.nextLine().trim(), formatter);
            } catch (DateTimeParseException e) {
                System.out.println("Invalid format. Use YYYY-MM-DD HH:MM:SS.");
            }
        }
    }

    private Integer promptInteger(String prompt) {
        System.out.print(prompt);
        String input = scanner.nextLine().trim();
        if (input.isEmpty()) return null;
        return Integer.parseInt(input);
    }

    private Double promptDouble(String prompt) {
        System.out.print(prompt);
        String input = scanner.nextLine().trim();
        if (input.isEmpty()) return null;
        return Double.parseDouble(input);
    }

    public static void main(String[] args) {
        String jdbcUrl = "jdbc:mysql://localhost:3306/G20_manpower?serverTimezone=Asia/Manila";
        try (Connection conn = DriverManager.getConnection(jdbcUrl, "root", "p@ssword");
             Scanner scanner = new Scanner(System.in)) {
            new ManpowerCLI(conn, scanner).start();
        } catch (SQLException e) {
            System.err.println("Fatal Database Connection Error: " + e.getMessage());
        }
    }
}