import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;

public class reportapp{

  private static final String SERVER_URL = "localhost:3308"; //3308 is the one in the comlabs, change if needed
  private static final String DB_NAME = ""; //change to actual name
  private static final String DB_USER = "root";
  private static final String DB_PASS = "p@ssword";

  private static void initDB(String filepath){
    //initializes DB, requires the filepath and file to exist
    //add catches so that when the file doesn't exist, it doesn't immediately crash
  }


  //i haven't checked the statements for the reports yet oops
  private static void report1(String filename, String thing /*add other args*/){
    String sql = """
      SELECT
        w.work_no,
        w.lastname,
        w.frstname,
        w.category AS current_category,
        w.workstat AS current_state,
        COUNT(d.dep_no) AS deployment_count,
        COUNT(DISTINCT d.req_no) AS distinct_request_count,
        MIN(d.started) AS earliest_actual_start,
        MAX(d.started) AS latest_actual_start,
      FROM 
        workers w    LEFT JOIN  deployments d
                     ON         w.work_no = d.work_no,
                     AND        d.started >= '2025-11-01'
                     AND        d.started <= '2026-10-31'
      WHERE
        w.regdate <= '2026-10-31'
      GROUP BY
        w.work_no,
        w.lastame,
        w.frstname,
        w.category,
        w.workstat,
      HAVING COUNT (d.dep_no) >= 0
      ORDER BY
        deployment_count DESC,
        w.work_no ASC;
      """;
  }

  private static void report2(String filename, String thing /*add other args*/){
    
  }
  
  private static void report3(String filename, String thing /*add other args*/){
    
  }
  
  private static void report4(String filename, String thing /*add other args*/){
    
  }

  private static void exporttocsv(/*args*/){
  
  }
  
  public static void main(String[] Args){
    //to add
  }
  
  
  
}
