package fold;

import java.math.BigDecimal;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.List;
import java.util.Random;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * The fold against the stored procedures on a real MySQL server (run by test/mysql.sh).
 * Both must accept the same rows and agree on every day's quantity and average cost.
 * Commission is zeroed: the SQL average leaves it out, the fold's includes it.
 */
public class MySqlDifferential {
  private static final long SEED = 20240601L;
  private static final int LEDGERS = 300;
  private static final int ATTEMPTS = 14;
  private static final int DAYS = 20;

  @Test public void theProceduresAgreeWithTheFold() throws SQLException {
    String url = System.getProperty("mysql.url", "jdbc:mysql://127.0.0.1:33306/portfolio_manager");
    int accepted = 0;
    int rejected = 0;
    try (Connection db = DriverManager.getConnection(url, "root",
            System.getProperty("mysql.password", "throwaway"))) {
      try (Statement s = db.createStatement()) {
        s.execute("SET FOREIGN_KEY_CHECKS = 0");
        for (String table : new String[]{"transaction", "stock", "portfolio", "user"}) {
          s.execute("TRUNCATE TABLE " + table);
        }
        s.execute("SET FOREIGN_KEY_CHECKS = 1");
        for (String ticker : Gen.TICKERS) {
          s.execute("call insert_new_stock('" + ticker + "','x','NASDAQ','2000-01-01','Active')");
        }
        s.execute("call insert_new_user('differential','x')");
      }
      try (CallableStatement insert = db.prepareCall("{ call insert_new_transaction(?,?,?,?,?,?,?) }");
           PreparedStatement position = db.prepareStatement(
                   "SELECT quantity_stock_till_date(?,?,?), stock_avg_till_date(?,?,?)")) {
        for (int i = 0; i < LEDGERS; i++) {
          int pid = portfolio(db, "p" + i);
          Ledger ledger = Ledger.of(List.of(), LocalDate.now());
          for (Tx g : Gen.attempts(new Random(SEED + i), ATTEMPTS, DAYS, false)) {
            Tx t = new Tx(g.ticker, g.date, g.type, g.quantity, g.price, BigDecimal.ZERO);
            boolean expected = ledger.canAdd(t);
            assertEquals("seed " + (SEED + i) + " " + t, expected, insert(insert, pid, t));
            if (expected) {
              ledger = ledger.with(t);
              accepted++;
            } else {
              rejected++;
            }
          }
          for (String ticker : ledger.tickers()) {
            for (int d = 0; d < DAYS; d++) {
              compare(position, ledger, pid, ticker, Gen.day(d), SEED + i);
            }
          }
        }
      }
    }
    System.out.println("differential: " + LEDGERS + " ledgers, " + accepted + " rows accepted, "
            + rejected + " rejected by both");
  }

  private static int portfolio(Connection db, String name) throws SQLException {
    try (Statement s = db.createStatement();
         ResultSet r = s.executeQuery("call insert_new_portfolio('" + name + "',1,'2024-01-01')")) {
      r.next();
      return r.getInt(1);
    }
  }

  private static boolean insert(CallableStatement call, int pid, Tx t) throws SQLException {
    call.setString(1, t.ticker);
    call.setInt(2, pid);
    call.setString(3, t.type.name());
    call.setBigDecimal(4, t.quantity);
    call.setBigDecimal(5, t.price);
    call.setDate(6, java.sql.Date.valueOf(t.date));
    call.setBigDecimal(7, t.commission);
    try {
      call.execute();
      return true;
    } catch (SQLException e) {
      if (!"45000".equals(e.getSQLState())) {
        throw e;
      }
      return false;
    }
  }

  private static void compare(PreparedStatement query, Ledger ledger, int pid, String ticker,
                              LocalDate day, long seed) throws SQLException {
    query.setDate(1, java.sql.Date.valueOf(day));
    query.setInt(2, pid);
    query.setString(3, ticker);
    query.setInt(4, pid);
    query.setString(5, ticker);
    query.setDate(6, java.sql.Date.valueOf(day));
    try (ResultSet r = query.executeQuery()) {
      r.next();
      Position expected = ledger.position(ticker, day);
      String where = "seed " + seed + " " + ticker + " " + day;
      assertEquals(where, expected.quantity.doubleValue(), r.getDouble(1), 0);
      assertEquals(where, expected.averagePrice().doubleValue(), r.getDouble(2), 1e-4);
    }
  }
}
