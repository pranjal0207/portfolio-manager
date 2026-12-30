package unit;

import static org.junit.Assert.*;
import static unit.FakeJdbc.row;

import java.sql.Date;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import models.StockDataModel;
import models.StockDataModelImpl;
import models.StockModel;
import models.StockModelImpl;
import models.User;
import utils.ConnectionHolder;
import utils.DBHandler;

public class DBHandlerTest {
  private FakeJdbc fake;
  private DBHandler db;
  private static final java.util.Date D = java.util.Date.from(java.time.LocalDate.of(2021, 3, 5)
          .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant());

  @Before public void setUp() throws SQLException {
    fake = new FakeJdbc();
    ConnectionHolder.getInstance().setFactory((u, p) -> fake.connection());
    db = new DBHandler("root", "pw");
  }

  @After public void tearDown() { ConnectionHolder.getInstance().reset(); }

  @Test public void loginReturnsTheUserWhenARowComesBack() throws SQLException {
    fake.on("login_user", FakeJdbc.account(7));
    User u = db.loginUser("ann", "pw");
    assertEquals("ann", u.getUserName());
    assertEquals(7, u.getUserId());
    assertEquals(Collections.singletonList("login_user(ann)"), fake.calls);
    assertEquals("result set was closed", 1, fake.closedResultSets);
  }

  @Test public void loginRefusesAnUnknownUserAWrongPasswordAndAStoredPlainPassword() {
    assertRefused("pw");
    fake.on("login_user", FakeJdbc.account(7));
    assertRefused("PW");
    fake.on("login_user", row("id", 7, "password", "pw"));
    assertRefused("pw");
  }

  private void assertRefused(String password) {
    try {
      db.loginUser("ann", password);
      fail("expected Invalid credentials");
    } catch (SQLException e) {
      assertEquals("Invalid credentials", e.getMessage());
    }
  }

  @Test public void signUpReturnsTheNewUser() throws SQLException {
    fake.on("insert_new_user", row("id", 9));
    assertEquals(9, db.signUpUser("bob", "pw").getUserId());
    assertTrue(fake.calls.get(0), fake.calls.get(0).startsWith("insert_new_user(bob, pbkdf2:600000:"));
  }

  @Test public void signUpWithoutARowReturnsNull() throws SQLException {
    assertNull(db.signUpUser("bob", "pw"));
  }

  @Test public void getAllPortfoliosSendsTheUserIdAsAString() throws SQLException {
    fake.on("get_all_portfolios", row("pname", "A"), row("pname", "B"));
    assertEquals(Arrays.asList("A", "B"), db.getAllPortfolios(3));
    assertEquals("get_all_portfolios(3)", fake.calls.get(0));
  }

  @Test public void getTotalStocks() throws SQLException {
    assertEquals(0, db.getTotalStocks());
    fake.on("get_total_stocks", row("total_stocks", 42));
    assertEquals(42, db.getTotalStocks());
  }

  @Test public void getAllStocks() throws SQLException {
    fake.on("get_all_stocks", row("stock_ticker", "AAPL"), row("stock_ticker", "MSFT"));
    assertEquals(Arrays.asList("AAPL", "MSFT"), db.getAllStocks());
  }

  @Test public void insertStocksCallsTheProcedureOncePerStock() throws SQLException {
    List<StockModel> stocks = Arrays.asList(
            StockModelImpl.getBuilder().stockTicker("AAPL").stockName("Apple").exchangeName("NASDAQ").ipoDate(D).build(),
            StockModelImpl.getBuilder().stockTicker("IBM").stockName("IBM").exchangeName("NYSE").ipoDate(D).build());
    db.insertStocks(stocks);
    assertEquals(2, fake.callsTo("insert_new_stock").size());
    assertTrue(fake.calls.get(0).startsWith("insert_new_stock(AAPL, Apple, NASDAQ, 2021-03-05, Active"));
    assertEquals(2, fake.closedResultSets);
  }

  @Test public void createPortfolioReturnsTheNewId() throws SQLException {
    fake.on("insert_new_portfolio", row("pid", 11));
    assertEquals(11, db.createPortfolio("Growth", 3, D));
    assertEquals("insert_new_portfolio(Growth, 3, 2021-03-05)", fake.calls.get(0));
    assertEquals("no row means id 0", 0, db.getPortfolioId(1, "none"));
  }

  @Test public void maxStockDataDateIsNullWithNoRowsAndADateOtherwise() throws SQLException {
    assertNull(db.getMaxAvailableStockDataDate("AAPL"));
    fake.on("get_max_available_stock_data_date", row("date", Date.valueOf("2021-03-05")));
    assertEquals(Date.valueOf("2021-03-05").getTime(), db.getMaxAvailableStockDataDate("AAPL").getTime());
  }

  @Test public void insertStockDataSendsOpenCloseLowHighVolumeInOrder() throws SQLException {
    StockDataModel m = new StockDataModelImpl("AAPL", D, 1.0, 4.0, 0.5, 2.0, 99);
    db.insertStockData("AAPL", Arrays.asList(m, m));
    assertEquals(2, fake.callsTo("insert_new_stock_data").size());
    // args: ticker, date, open, close, low, high, volume
    assertEquals("insert_new_stock_data(AAPL, 2021-03-05, 1.0, 2.0, 0.5, 4.0, 99.0)", fake.calls.get(0));
  }

  @Test public void stockPriceOnADateIsZeroWhenMissing() throws SQLException {
    assertEquals(0.0, db.getStockPriceOnADate("AAPL", D), 0);
    fake.on("get_stock_data_for_date", row("close", 123.45));
    assertEquals(123.45, db.getStockPriceOnADate("AAPL", D), 0);
  }

  @Test public void addTransactionSendsEveryColumn() throws SQLException {
    db.addTransaction(5, "AAPL", "BUY", 10, 100.5, D, 2.5);
    assertEquals("insert_new_transaction(AAPL, 5, BUY, 10.0, 100.5, 2021-03-05, 2.5)", fake.calls.get(0));
  }

  @Test public void getPortfolioId() throws SQLException {
    fake.on("get_portfolio_id", row("pid", 8));
    assertEquals(8, db.getPortfolioId(1, "Growth"));
    assertEquals("get_portfolio_id(1, Growth)", fake.calls.get(0));
  }

  @Test public void addStrategyReturnsTheStrategyId() throws SQLException {
    fake.on("insert_new_strategy", row("sid", 4));
    assertEquals(4, db.addStrategy("s", 2, D, D, 500, 1.5, 7));
    assertEquals("insert_new_strategy(s, 2, 2021-03-05, 2021-03-05, 500.0, 1.5, 7)", fake.calls.get(0));
  }

  @Test public void strategyElementRunAndDeleteAndBroker() throws SQLException {
    db.addStrategyElement(4, "AAPL", 60.0);
    db.runStrategy(4);
    db.deletePortfolio(1, "Growth");
    db.addBroker(1, "Fidelity");
    assertEquals(Arrays.asList("insert_new_strategy_element(4, AAPL, 60.0)", "run_strategy(4)",
            "delete_portfolio(1, Growth)", "add_broker(1, Fidelity)"), fake.calls);
    assertEquals(4, fake.closedResultSets);
  }

  @Test public void compositionRowsBecomeFiveStringColumns() throws SQLException {
    fake.on("get_portfolio_composition", row("stock_ticker", "AAPL", "stock_name", "Apple",
            "avg_price", 100.0, "total_quantity", 5.0, "last_transaction_date", Date.valueOf("2021-03-05")));
    List<List<String>> c = db.getPortfolioComposition(1, "Growth", D);
    assertEquals(Collections.singletonList(Arrays.asList("AAPL", "Apple", "5.0", "100.0", "2021-03-05")), c);
  }

  @Test public void portfolioValueAndCostBasisKeepTheirCents() throws SQLException {
    fake.on("get_portfolio_value_on_a_date", row("value", 1234.56));
    fake.on("get_portfolio_cost_basis", row("cost_basis", 99.99));
    assertEquals(1234.56, db.getPortfolioValueByDate(1, "G", D), 0);
    assertEquals(99.99, db.getCostBasis(1, "G", D), 0);
  }

  @Test public void valueAndCostBasisAreZeroWithNoRows() throws SQLException {
    assertEquals(0.0, db.getPortfolioValueByDate(1, "G", D), 0);
    assertEquals(0.0, db.getCostBasis(1, "G", D), 0);
  }

  @Test public void modifyElementsMapTickerToQuantity() throws SQLException {
    fake.on("get_portfolio_composition",
            row("stock_ticker", "AAPL", "total_quantity", 5.0), row("stock_ticker", "IBM", "total_quantity", 2.0));
    Map<String, Double> m = db.getPortfolioElementsForModify(1, "G");
    assertEquals(2, m.size());
    assertEquals(5.0, m.get("AAPL"), 0);
    assertEquals(2.0, m.get("IBM"), 0);
  }

  @Test public void stockPricesMapDateToClose() throws SQLException {
    fake.on("get_stock_price_dates", row("date", Date.valueOf("2021-03-04"), "price", 10.0),
            row("date", Date.valueOf("2021-03-05"), "price", 11.0));
    Map<java.util.Date, Double> m = db.getStockPrices("AAPL", D, D);
    assertEquals(11.0, m.get(Date.valueOf("2021-03-05")), 0);
    assertEquals(2, m.size());
  }

  @Test public void profileDetailsAndUpdate() throws SQLException {
    fake.on("get_profile_details", row("nick_name", "Annie", "phone_number", "555"));
    assertArrayEquals(new String[]{"Annie", "555"}, db.getProfileDetails(1));
    db.updateProfile(1, "A", "1", "p");
    assertTrue(fake.calls.get(1), fake.calls.get(1).startsWith("update_profile_details(1, A, 1, pbkdf2:"));
    db.updateProfile(1, "A", "1", "");
    assertEquals("update_profile_details(1, A, 1, null)", fake.calls.get(2));
  }

  @Test public void brokersAndCommissions() throws SQLException {
    fake.on("get_all_brokers", row("broker_name", "Fidelity"), row("broker_name", "Schwab"));
    fake.on("get_brokers_for_user", row("broker_name", "Fidelity", "commission", 4.5));
    assertEquals(Arrays.asList("Fidelity", "Schwab"), db.getAllBrokers());
    assertEquals(Collections.singletonMap("Fidelity", 4.5), db.getBrokerCommissions(1));
  }

  @Test public void sqlExceptionsPropagateAndNothingIsSwallowed() {
    fake.failOn("login_user", "boom");
    try { db.loginUser("a", "b"); fail(); } catch (SQLException e) { assertEquals("boom", e.getMessage()); }
  }

  @Test public void twoHandlersShareTheSingletonConnection() throws SQLException {
    new DBHandler("root", "pw").getTotalStocks();
    db.getTotalStocks();
    assertEquals(2, fake.callsTo("get_total_stocks").size()); // both reached the same fake
  }
}
