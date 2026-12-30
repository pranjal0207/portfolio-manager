package unit;

import static org.junit.Assert.*;
import static unit.FakeJdbc.row;

import java.sql.Date;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import models.Model;
import models.StockDataModel;
import models.StockDataModelImpl;
import models.StockModel;
import models.StockModelImpl;
import utils.ChartPlot;
import utils.ConnectionHolder;
import utils.StockDataAPIModel;

public class ModelTest {
  private FakeJdbc fake;
  private Model model;
  private final List<String> apiCalls = new ArrayList<>();

  private final StockDataAPIModel api = new StockDataAPIModel() {
    @Override public List<StockDataModel> getTimeSeriesDataForAStock(String t) {
      apiCalls.add("prices:" + t);
      return Arrays.<StockDataModel>asList(new StockDataModelImpl(t, new java.util.Date(0), 1, 2, 0.5, 1.5, 3));
    }
    @Override public List<StockModel> getSupportedStocks() {
      apiCalls.add("listing");
      return Arrays.<StockModel>asList(StockModelImpl.getBuilder().stockTicker("AAPL").stockName("Apple")
              .exchangeName("NASDAQ").ipoDate(new java.util.Date(0)).build());
    }
  };

  private static java.util.Date day(String iso) {
    return java.util.Date.from(LocalDate.parse(iso).atStartOfDay(ZoneId.systemDefault()).toInstant());
  }

  @Before public void setUp() throws SQLException {
    fake = new FakeJdbc();
    ConnectionHolder.getInstance().setFactory((u, p) -> fake.connection());
    model = new Model("root", "pw", api);
  }

  @After public void tearDown() { ConnectionHolder.getInstance().reset(); }

  private void login() throws SQLException {
    fake.on("login_user", FakeJdbc.account(1));
    assertTrue(model.loginUser("ann", "pw"));
  }

  @Test public void loginSetsTheUserAndFailedLoginClearsIt() throws SQLException {
    try {
      model.loginUser("ann", "bad");
      fail("expected Invalid credentials");
    } catch (SQLException expected) {
      assertEquals("Invalid credentials", expected.getMessage());
    }
    assertNull(model.getUser());
    login();
    assertEquals(1, model.getUser().getUserId());
    assertEquals("ann", model.getUser().getUserName());
  }

  @Test public void signUpSetsTheUser() throws SQLException {
    assertFalse(model.signUp("bob", "pw"));
    fake.on("insert_new_user", row("id", 2));
    assertTrue(model.signUp("bob", "pw"));
    assertEquals(2, model.getUser().getUserId());
    model.setUser(null);
    assertNull(model.getUser());
  }

  @Test public void portfoliosAreListedForTheLoggedInUser() throws SQLException {
    login();
    fake.on("get_all_portfolios", row("pname", "G"));
    assertEquals(Collections.singletonList("G"), model.getAllPortfolios());
    assertEquals("get_all_portfolios(1)", fake.callsTo("get_all_portfolios").get(0));
  }

  @Test public void stockListingIsFetchedFromTheApiAndStored() throws SQLException {
    model.getAllStocksFromAPI();
    assertEquals(Collections.singletonList("listing"), apiCalls);
    assertEquals(1, fake.callsTo("insert_new_stock").size());
  }

  @Test public void totalStocksAndAllStocksPassThrough() throws SQLException {
    fake.on("get_total_stocks", row("total_stocks", 3));
    fake.on("get_all_stocks", row("stock_ticker", "A"));
    assertEquals(3, model.getTotalStocks());
    assertEquals(Collections.singletonList("A"), model.getAllStocks());
  }

  @Test public void createPortfolioUsesTheLoggedInUser() throws SQLException {
    login();
    fake.on("insert_new_portfolio", row("pid", 6));
    assertEquals(6, model.createPortfolio("Growth"));
    assertTrue(fake.callsTo("insert_new_portfolio").get(0).startsWith("insert_new_portfolio(Growth, 1, "));
  }

  @Test public void priceIsNotDownloadedWhenTheCacheIsNewEnough() throws SQLException {
    fake.on("get_max_available_stock_data_date", row("date", Date.valueOf("2021-03-10")));
    fake.on("get_stock_data_for_date", row("close", 50.0));
    assertEquals(50.0, model.getStockPriceOnADate("AAPL", day("2021-03-05")), 0);
    assertTrue(model.doesPriceExistOnADate("AAPL", day("2021-03-05")));
    assertTrue(apiCalls.isEmpty());
  }

  @Test public void priceIsDownloadedWhenTheCacheIsEmptyOrOlderThanTheDate() throws SQLException {
    model.fetchStockData("AAPL", day("2021-03-05"));            // no max date at all
    assertEquals(Collections.singletonList("prices:AAPL"), apiCalls);
    fake.on("get_max_available_stock_data_date", row("date", Date.valueOf("2021-03-01")));
    model.fetchStockData("MSFT", day("2021-03-05"));            // cache older than requested
    assertEquals(2, apiCalls.size());
    assertEquals(2, fake.callsTo("insert_new_stock_data").size());
  }

  @Test public void aTickerIsDownloadedOnceADayHoweverOftenAClosedDayAsks() throws SQLException {
    fake.on("get_max_available_stock_data_date", row("date", Date.valueOf("2021-03-05")));
    model.fetchStockData("AAPL", day("2021-03-06"));
    model.fetchStockData("AAPL", day("2021-03-06"));
    model.fetchStockData("AAPL", day("2021-03-07"));
    assertEquals(Collections.singletonList("prices:AAPL"), apiCalls);
  }

  @Test public void anApiOrParserFailureArrivesAsASqlExceptionAndIsRetried() throws SQLException {
    final int[] asked = {0};
    Model broken = new Model("root", "pw", new StockDataAPIModel() {
      @Override public List<StockDataModel> getTimeSeriesDataForAStock(String t) {
        asked[0]++;
        throw new NumberFormatException("bad row");
      }

      @Override public List<StockModel> getSupportedStocks() {
        throw new IllegalStateException("no key");
      }
    });
    for (int i = 0; i < 2; i++) {
      try {
        broken.fetchStockData("AAPL", day("2021-03-05"));
        fail();
      } catch (SQLException e) {
        assertEquals("Could not get market data: bad row", e.getMessage());
      }
    }
    assertEquals(2, asked[0]);
    try {
      broken.getAllStocksFromAPI();
      fail();
    } catch (SQLException e) {
      assertEquals("Could not get market data: no key", e.getMessage());
    }
  }

  @Test public void missingPriceMeansDoesPriceExistIsFalse() throws SQLException {
    fake.on("get_max_available_stock_data_date", row("date", Date.valueOf("2021-03-10")));
    assertFalse(model.doesPriceExistOnADate("AAPL", day("2021-03-05")));
  }

  @Test public void transactionAndStrategyCallsReachTheDatabase() throws SQLException {
    fake.on("get_portfolio_id", row("pid", 9));
    fake.on("insert_new_strategy", row("sid", 4));
    model.addTransaction(9, "AAPL", "SELL", 2, 10.0, day("2021-03-05"), 1.0);
    assertEquals(9, model.getPortfolioId(1, "G"));
    assertEquals(4, model.addStrategy("s", 9, day("2021-03-05"), day("2021-04-05"), 100, 1, 7));
    model.addStrategyElement(4, "AAPL", 100.0);
    model.runStrategy(4);
    model.deletePortfolio(1, "G");
    assertEquals(1, fake.callsTo("run_strategy").size());
    assertEquals(1, fake.callsTo("delete_portfolio").size());
    assertTrue(fake.callsTo("insert_new_transaction").get(0).contains("SELL"));
  }

  @Test public void profileBrokerAndCompositionPassThrough() throws SQLException {
    fake.on("get_profile_details", row("nick_name", "n", "phone_number", "p"));
    fake.on("get_all_brokers", row("broker_name", "Fidelity"));
    fake.on("get_brokers_for_user", row("broker_name", "Fidelity", "commission", 2.0));
    fake.on("get_portfolio_value_on_a_date", row("value", 500));
    fake.on("get_portfolio_cost_basis", row("cost_basis", 400));
    fake.on("get_portfolio_composition", row("stock_ticker", "AAPL", "stock_name", "Apple", "avg_price", 10.0,
            "total_quantity", 3.0, "last_transaction_date", Date.valueOf("2021-03-05")));
    assertEquals("n", model.getProfileDetails(1)[0]);
    model.updateProfile(1, "n", "p", "w");
    assertEquals(Collections.singletonList("Fidelity"), model.getAllBrokers());
    model.addBroker(1, "Schwab");
    assertEquals(Collections.singletonMap("Fidelity", 2.0), model.getBrokerCommissions(1));
    assertEquals(500.0, model.getPortfolioValueByDate(1, "G", day("2021-03-05")), 0);
    assertEquals(400.0, model.getCostBasis(1, "G", day("2021-03-05")), 0);
    assertEquals(1, model.getPortfolioComposition(1, "G", day("2021-03-05")).size());
    assertEquals(3.0, model.getPortfolioElementsForModify(1, "G").get("AAPL"), 0);
  }

  // --- performance charts and the look-back rule ---

  @Test public void portfolioChartLooksBackOverAWeekendGapToTheLastTradingDay() throws SQLException {
    login();
    // value exists only on Fri 2021-03-05 and Mon 2021-03-08; the range is Sat..Mon
    fake.on("get_portfolio_value_on_a_date", p -> {
      String d = String.valueOf(p.get(3));
      return d.equals("2021-03-05") ? Collections.singletonList(row("value", 100))
              : d.equals("2021-03-08") ? Collections.singletonList(row("value", 120))
              : Collections.<Map<String, Object>>emptyList();
    });
    ChartPlot plot = model.getPerformanceForPortfolio(day("2021-03-06"), day("2021-03-08"), "G");
    // Saturday and Sunday are both moved to Friday by the range builder, so the map has two keys.
    // Neither bar may be empty because every requested day resolves to a priced day.
    assertEquals(2, plot.getPlots().size());
    for (int bar : plot.getPlots().values()) assertTrue("bar must be non-zero", bar > 0);
  }

  @Test public void lookBackGivesUpAfterTenDaysAndKeepsTheOriginalDate() throws SQLException {
    login();
    // no value on any date: every bar is 0
    ChartPlot plot = model.getPerformanceForPortfolio(day("2021-03-01"), day("2021-03-03"), "G");
    assertEquals(3, plot.getPlots().size());
    for (int bar : plot.getPlots().values()) assertEquals(0, bar);
    // 10 look-back steps per empty date, plus the first read: calls are bounded, not infinite
    assertTrue(fake.callsTo("get_portfolio_value_on_a_date").size() < 100);
  }

  @Test public void stockChartIsBuiltFromCachedPricesWithLookBack() throws SQLException {
    fake.on("get_stock_price_dates", row("date", Date.valueOf("2021-03-04"), "price", 10.0),
            row("date", Date.valueOf("2021-03-05"), "price", 12.0));
    ChartPlot plot = model.getPerformanceForStock("AAPL", day("2021-03-04"), day("2021-03-08"));
    assertTrue(apiCalls.isEmpty());
    assertFalse(plot.getPlots().isEmpty());
  }

  @Test public void stockChartDownloadsPricesWhenTheCacheHasNone() throws SQLException {
    ChartPlot plot = model.getPerformanceForStock("AAPL", day("2021-03-04"), day("2021-03-05"));
    assertEquals(Collections.singletonList("prices:AAPL"), apiCalls);
    assertEquals(2, fake.callsTo("get_stock_price_dates").size()); // asked, downloaded, asked again
    assertNotNull(plot);
  }

  /** Exposes the protected look-back helpers. */
  private static final class Probe extends Model {
    Probe() throws SQLException { super("root", "pw"); }
    java.util.Date back(String p, java.util.Date d) throws SQLException { return getPreviousWorkingDateFromPortfolioData(p, d); }
    java.util.Date backStock(Map<java.util.Date, Double> m, java.util.Date d) throws SQLException {
      return getPreviousWorkingDateFromStockData(m, "AAPL", d);
    }
  }

  @Test public void theTwoArgumentConstructorUsesTheConnectionHolder() throws SQLException {
    new Model("root", "pw2");
    fake.on("get_total_stocks", row("total_stocks", 4));
    assertEquals(4, new Model("root", "pw2").getTotalStocks());
  }

  @Test public void lookBackReturnsTheSameDateWhenItAlreadyHasAValue() throws SQLException {
    login();
    fake.on("get_portfolio_value_on_a_date", row("value", 10));
    Probe probe = new Probe();
    probe.setUser(model.getUser());
    java.util.Date d = day("2021-03-05");
    assertEquals(d, probe.back("G", d));
  }

  @Test public void lookBackStepsToTheLastDateWithAValueAndGivesUpAfterTenDays() throws SQLException {
    login();
    fake.on("get_portfolio_value_on_a_date", p -> "2021-03-03".equals(String.valueOf(p.get(3)))
            ? Collections.singletonList(row("value", 10)) : Collections.<Map<String, Object>>emptyList());
    Probe probe = new Probe();
    probe.setUser(model.getUser());
    java.util.Date found = probe.back("G", day("2021-03-06"));
    assertEquals("2021-03-03", new java.text.SimpleDateFormat("yyyy-MM-dd").format(found));
    java.util.Date far = day("2021-04-30");
    assertEquals("nothing within ten days: the original date comes back", far, probe.back("G", far));
  }

  @Test public void stockLookBackMirrorsThePortfolioRule() throws SQLException {
    Probe probe = new Probe();
    Map<java.util.Date, Double> prices = new java.util.HashMap<>();
    prices.put(day("2021-03-03"), 10.0);
    assertEquals(day("2021-03-03"), probe.backStock(prices, day("2021-03-03")));
    assertEquals(day("2021-03-03"), probe.backStock(prices, day("2021-03-06")));
    assertEquals(day("2021-04-30"), probe.backStock(prices, day("2021-04-30")));
  }
}
