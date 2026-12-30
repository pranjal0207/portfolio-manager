package unit;

import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import controller.GUIController;
import models.Model;
import models.StockDataModel;
import models.StockModel;
import models.User;
import utils.ConnectionHolder;
import utils.DBHandler;
import utils.StockDataAPIModel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Runs the stored procedures on a real MySQL server, through DBHandler and the controller.
 * Not part of coverage.sh: use test/mysql.sh, which starts the server. It empties every table.
 */
public class MySqlIT {
  private static final String URL = System.getProperty("mysql.url",
          "jdbc:mysql://127.0.0.1:33306/portfolio_manager");
  private static final String PASSWORD = System.getProperty("mysql.password", "throwaway");

  private static final StockDataAPIModel NO_API = new StockDataAPIModel() {
    @Override public List<StockDataModel> getTimeSeriesDataForAStock(String ticker) {
      return new ArrayList<>();
    }

    @Override public List<StockModel> getSupportedStocks() {
      return new ArrayList<>();
    }
  };

  private final TimeZone zone = TimeZone.getDefault();
  private Connection raw;
  private DBHandler db;
  private int user;
  private int pid;

  @Before public void freshData() throws Exception {
    raw = DriverManager.getConnection(URL, "root", PASSWORD);
    sql("SET FOREIGN_KEY_CHECKS = 0");
    for (String table : new String[]{"transaction", "strategy_element", "strategy", "stock_data",
        "stock", "user_broker_element", "portfolio", "user"}) {
      sql("TRUNCATE TABLE " + table);
    }
    sql("SET FOREIGN_KEY_CHECKS = 1");
    sql("call insert_new_stock('AAA','a','NASDAQ','2000-01-01','Active')");
    sql("call insert_new_stock('BBB','b','NASDAQ','2000-01-01','Active')");
    connect();
    user = db.signUpUser("ann", "secret").getUserId();
    pid = db.createPortfolio("p", user, day("2024-01-01"));
  }

  @After public void close() throws SQLException {
    TimeZone.setDefault(zone);
    ConnectionHolder.getInstance().reset();
    raw.close();
  }

  private void connect() throws SQLException {
    ConnectionHolder.getInstance().setFactory((u, p) -> DriverManager.getConnection(URL, u, p));
    db = new DBHandler("root", PASSWORD);
  }

  private void sql(String statement) throws SQLException {
    try (Statement s = raw.createStatement()) {
      s.execute(statement);
    }
  }

  private String one(String query) throws SQLException {
    try (Statement s = raw.createStatement(); ResultSet r = s.executeQuery(query)) {
      return r.next() ? r.getString(1) : null;
    }
  }

  private static Date day(String text) throws ParseException {
    return new SimpleDateFormat("yyyy-MM-dd").parse(text);
  }

  private void close(String ticker, String date, double price) throws SQLException {
    sql("call insert_new_stock_data('" + ticker + "','" + date + "'," + price + "," + price + ","
            + price + "," + price + ",100)");
  }

  private void trade(String type, int quantity, double price, String date) throws Exception {
    db.addTransaction(pid, "AAA", type, quantity, price, day(date), 0);
  }

  private static void assertRejected(SqlAction action) throws Exception {
    try {
      action.run();
      fail("expected the database to reject this");
    } catch (SQLException expected) {
      // the procedure signalled
    }
  }

  private interface SqlAction {
    void run() throws Exception;
  }

  private String average(String date) throws Exception {
    return db.getPortfolioComposition(user, "p", day(date)).get(0).get(3);
  }

  private int strategy(String start, String end, int frequency, double amount, double commission)
          throws Exception {
    int id = db.addStrategy("s", pid, day(start), day(end), amount, commission, frequency);
    db.addStrategyElement(id, "AAA", 100.0);
    return id;
  }

  private String boughtOn() throws SQLException {
    return one("SELECT GROUP_CONCAT(transaction_date ORDER BY transaction_date) FROM transaction");
  }

  // --- money, sells, average, dates ---

  @Test public void valueAndCostBasisKeepTheCents() throws Exception {
    close("AAA", "2024-03-01", 41.15);
    db.addTransaction(pid, "AAA", "BUY", 3, 12.34, day("2024-03-01"), 0.5);
    assertEquals(123.45, db.getPortfolioValueByDate(user, "p", day("2024-03-01")), 1e-9);
    assertEquals(37.52, db.getCostBasis(user, "p", day("2024-03-01")), 1e-9);
  }

  @Test public void aStockNotYetHeldDoesNotBlankTheValue() throws Exception {
    close("AAA", "2024-03-01", 10);
    trade("BUY", 2, 10, "2024-03-01");
    db.addTransaction(pid, "BBB", "BUY", 1, 5, day("2024-03-04"), 0);
    assertEquals(20, db.getPortfolioValueByDate(user, "p", day("2024-03-01")), 1e-9);
  }

  @Test public void aBackDatedSellIsCheckedAgainstLaterDates() throws Exception {
    trade("BUY", 10, 10, "2024-03-01");
    trade("SELL", 10, 10, "2024-03-05");
    assertRejected(() -> trade("SELL", 5, 10, "2024-03-04"));
  }

  @Test public void aBackDatedSellThatStillFitsIsAccepted() throws Exception {
    trade("BUY", 10, 10, "2024-03-01");
    trade("SELL", 4, 10, "2024-03-05");
    trade("SELL", 6, 10, "2024-03-04");
    assertRejected(() -> trade("SELL", 1, 10, "2024-03-02"));
  }

  @Test public void aPartialSellLeavesTheAverageCostAlone() throws Exception {
    trade("BUY", 10, 100, "2024-03-01");
    trade("SELL", 5, 200, "2024-03-04");
    assertEquals("100.0", average("2024-03-04"));
  }

  @Test public void theAverageRestartsAfterSellingEverything() throws Exception {
    trade("BUY", 10, 100, "2024-03-01");
    trade("SELL", 10, 200, "2024-03-04");
    assertEquals("0.0", average("2024-03-04"));
    trade("BUY", 2, 30, "2024-03-05");
    assertEquals("30.0", average("2024-03-05"));
  }

  @Test public void aDayAppliesItsBuysBeforeItsSells() throws Exception {
    trade("BUY", 10, 100, "2024-03-01");
    trade("SELL", 5, 500, "2024-03-04");
    trade("BUY", 10, 40, "2024-03-04");
    assertEquals("70.0", average("2024-03-04"));
  }

  @Test public void todayIsAllowedAndTomorrowIsNot() throws Exception {
    LocalDate today = LocalDate.parse(one("SELECT CURDATE()"));
    trade("BUY", 1, 10, today.toString());
    assertRejected(() -> trade("BUY", 1, 10, today.plusDays(1).toString()));
  }

  @Test public void fractionsAddExactly() throws Exception {
    String buy = "call insert_new_transaction('AAA'," + pid + ",";
    sql(buy + "'BUY',0.7,1,'2024-03-01',0)");
    sql(buy + "'BUY',0.1,1,'2024-03-02',0)");
    sql(buy + "'SELL',0.8,1,'2024-03-03',0)");
  }

  // --- strategies ---

  @Test public void aZeroFrequencyIsRejected() throws Exception {
    assertRejected(() -> db.addStrategy("s", pid, day("2024-03-01"), day("2024-03-08"), 100, 0, 0));
  }

  @Test(timeout = 20000) public void aClosedDayRollsForwardToTheNextClose() throws Exception {
    close("AAA", "2024-03-04", 10);
    db.runStrategy(strategy("2024-03-02", "2024-03-02", 7, 100, 0));
    assertEquals("2024-03-04", boughtOn());
  }

  @Test(timeout = 20000) public void aDateWithNoLaterCloseIsSkipped() throws Exception {
    close("AAA", "2024-03-01", 10);
    db.runStrategy(strategy("2024-03-01", "2024-03-08", 7, 100, 0));
    assertEquals("2024-03-01", boughtOn());
  }

  @Test(timeout = 20000) public void aStockWithNoPricesAtAllIsAnError() throws Exception {
    int id = strategy("2024-03-01", "2024-03-08", 7, 100, 0);
    assertRejected(() -> db.runStrategy(id));
  }

  @Test(timeout = 20000) public void anEndDateInTheFutureStopsAtToday() throws Exception {
    LocalDate today = LocalDate.parse(one("SELECT CURDATE()"));
    close("AAA", today.minusDays(7).toString(), 10);
    close("AAA", today.toString(), 10);
    db.runStrategy(strategy(today.minusDays(7).toString(), today.plusDays(30).toString(), 7, 100, 0));
    assertEquals(today.minusDays(7) + "," + today, boughtOn());
  }

  private RecordingView saveStrategy(String end, String amount, String commission) throws Exception {
    Model model = new Model("root", PASSWORD, NO_API);
    model.setUser(new User("ann", user));
    RecordingView view = new RecordingView();
    new GUIController(model, view.view).saveStrategy("p", "Dollar Cost Averaging", "s", amount,
            commission, LocalDate.now().minusDays(7).toString(), end, "7",
            Collections.singletonList("AAA"), Collections.singletonList("100"));
    return view;
  }

  @Test(timeout = 20000) public void aBlankEndDateRunsUpToToday() throws Exception {
    close("AAA", LocalDate.now().minusDays(7).toString(), 10);
    close("AAA", LocalDate.now().toString(), 10);
    RecordingView view = saveStrategy("", "100", "0");
    assertTrue(view.events.toString(), view.saw("showAddStrategySuccessPopup"));
    assertEquals("2", one("SELECT COUNT(*) FROM transaction"));
  }

  @Test(timeout = 20000) public void aFailedRunDoesNotReportSuccess() throws Exception {
    close("AAA", LocalDate.now().minusDays(7).toString(), 10);
    RecordingView view = saveStrategy(LocalDate.now().minusDays(7).toString(), "10", "20");
    assertTrue(view.events.toString(), view.saw("showMessageDialog"));
    assertFalse(view.events.toString(), view.saw("showAddStrategySuccessPopup"));
  }

  // --- time zones ---

  private void assertFiveBars(Map<String, Integer> plots) {
    assertEquals(plots.toString(), 5, plots.size());
    for (int height : plots.values()) {
      assertTrue(plots.toString(), height > 0);
    }
    assertEquals(plots.toString(), "04 Mar 2024", plots.keySet().iterator().next());
  }

  private void chartsFindTheirPrices(String zoneId) throws Exception {
    TimeZone.setDefault(TimeZone.getTimeZone(zoneId));
    connect();
    for (int d = 4; d <= 8; d++) {
      close("AAA", "2024-03-0" + d, 10 + d);
    }
    trade("BUY", 1, 10, "2024-03-04");
    Model model = new Model("root", PASSWORD, NO_API);
    model.setUser(new User("ann", user));
    assertFiveBars(model.getPerformanceForStock("AAA", day("2024-03-04"), day("2024-03-08")).getPlots());
    assertFiveBars(model.getPerformanceForPortfolio(day("2024-03-04"), day("2024-03-08"), "p").getPlots());
  }

  @Test public void chartsWorkInKolkata() throws Exception {
    chartsFindTheirPrices("Asia/Kolkata");
  }

  @Test public void chartsWorkInLosAngeles() throws Exception {
    chartsFindTheirPrices("America/Los_Angeles");
  }

  @Test public void chartsWorkInNewYork() throws Exception {
    chartsFindTheirPrices("America/New_York");
  }

  // --- passwords ---

  @Test public void passwordsAreStoredHashedAndNeverReadBackByTheProfile() throws Exception {
    assertNotEquals("secret", one("SELECT password FROM user"));
    assertEquals(user, db.loginUser("ann", "secret").getUserId());
    assertRejected(() -> db.loginUser("ann", "Secret"));
    assertRejected(() -> db.loginUser("nobody", "secret"));
    assertFalse(Arrays.asList(db.getProfileDetails(user)).contains(one("SELECT password FROM user")));
  }

  @Test public void savingTheProfileWithABlankPasswordKeepsTheOldOne() throws Exception {
    db.updateProfile(user, "Annie", "555", "");
    assertEquals(user, db.loginUser("ann", "secret").getUserId());
    db.updateProfile(user, "Annie", "555", "changed");
    assertEquals(user, db.loginUser("ann", "changed").getUserId());
    assertRejected(() -> db.loginUser("ann", "secret"));
  }
}
