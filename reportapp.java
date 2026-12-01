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
