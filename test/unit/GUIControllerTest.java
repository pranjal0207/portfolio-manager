package unit;

import static org.junit.Assert.*;
import static unit.FakeJdbc.row;

import java.security.Permission;
import java.sql.Date;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import controller.GUIController;
import models.Model;
import models.StockDataModel;
import models.StockModel;
import utils.ConnectionHolder;
import utils.StockDataAPIModel;

/** The controller driven through its Features methods, with a recording view and a fake JDBC connection. */
public class GUIControllerTest {
  private FakeJdbc fake;
  private RecordingView rv;
  private GUIController c;
  private Model model;
  private int listingFetches;

  private final StockDataAPIModel api = new StockDataAPIModel() {
    @Override public List<StockDataModel> getTimeSeriesDataForAStock(String t) { return new ArrayList<>(); }
    @Override public List<StockModel> getSupportedStocks() { listingFetches++; return new ArrayList<>(); }
  };

  @Before public void setUp() throws SQLException {
    fake = new FakeJdbc();
    rv = new RecordingView();
    ConnectionHolder.getInstance().setFactory((u, p) -> fake.connection());
    fake.on("get_total_stocks", row("total_stocks", 5));
    fake.on("get_all_brokers", row("broker_name", "Fidelity"));
    model = new Model("root", "pw", api);
    c = new GUIController(model, rv.view);
  }

  @After public void tearDown() { ConnectionHolder.getInstance().reset(); }

  private void login() {
    fake.on("login_user", row("id", 1));
    fake.on("get_all_portfolios", row("pname", "G"));
    c.login("ann", "pw");
    rv.events.clear();
  }

  private static String today(int plusDays) { return LocalDate.now().plusDays(plusDays).toString(); }

  // --- construction ---

  @Test public void startupSendsBrokersToTheViewAndSkipsTheListingWhenStocksExist() {
    assertTrue(rv.saw("addFeatures"));
    assertTrue(rv.events.contains("setBrokers([Fidelity])"));
    assertEquals(0, listingFetches);
    assertFalse(rv.saw("showProcessingPopup"));
    c.start(); // no-op, must not throw
  }

  @Test public void startupDownloadsTheStockListingWhenTheTableIsEmpty() throws SQLException {
    FakeJdbc empty = new FakeJdbc().on("get_total_stocks", row("total_stocks", 0));
    ConnectionHolder.getInstance().setFactory((u, p) -> empty.connection());
    RecordingView v = new RecordingView();
    new GUIController(new Model("root", "pw2", api), v.view);
    assertEquals(1, listingFetches);
    assertTrue(v.saw("showProcessingPopup"));
    assertTrue(v.saw("closeProcessingPopup"));
  }

  @Test public void startupReportsADatabaseFailure() throws SQLException {
    FakeJdbc bad = new FakeJdbc().failOn("get_total_stocks", "db down");
    ConnectionHolder.getInstance().setFactory((u, p) -> bad.connection());
    RecordingView v = new RecordingView();
    new GUIController(new Model("root", "pw3", api), v.view);
    assertTrue(v.events.contains("showMessageDialog(Failed to fetch stocks from database)"));
    assertTrue(v.saw("closeProcessingPopup"));
  }

  // --- login / signup / logout ---

  @Test public void successfulLoginOpensTheMainMenu() {
    fake.on("login_user", row("id", 1));
    fake.on("get_all_portfolios", row("pname", "G"));
    c.login("ann", "pw");
    assertTrue(rv.events.contains("openMainMenuLayout(ann, 1, [G])"));
    assertTrue(rv.saw("clearLoginPageInputs"));
  }

  @Test public void unknownUserGetsThePrompt() {
    c.login("ann", "bad");
    assertTrue(rv.saw("showNoUserFoundPrompt"));
    assertFalse(rv.saw("openMainMenuLayout"));
  }

  @Test public void loginDatabaseErrorsAreShown() {
    fake.failOn("login_user", "bad query");
    c.login("a", "b");
    assertEquals("showMessageDialog(bad query)", rv.last());
    fake.on("login_user", row("id", 1)).failOn("get_all_portfolios", "no portfolios");
    c.login("a", "b");
    assertEquals("showMessageDialog(no portfolios)", rv.last());
    assertFalse(rv.saw("clearLoginPageInputs"));
  }

  @Test public void signUpAddsBrokersAndOpensTheMenu() {
    fake.on("insert_new_user", row("id", 2));
    fake.on("get_all_portfolios");
    c.signUp("bob", "pw", Arrays.asList("Fidelity", "Schwab"));
    assertEquals(2, fake.callsTo("add_broker").size());
    assertEquals("add_broker(2, Fidelity)", fake.callsTo("add_broker").get(0));
    assertTrue(rv.events.contains("openMainMenuLayout(bob, 2, [])"));
  }

  @Test public void signUpFailureCases() {
    c.signUp("bob", "pw", Collections.emptyList());
    assertEquals("showMessageDialog(Failed to sign up, please try again.)", rv.last());
    fake.failOn("insert_new_user", "dup");
    c.signUp("bob", "pw", Collections.emptyList());
    assertEquals("showMessageDialog(dup)", rv.last());
  }

  @Test public void signUpKeepsGoingWhenABrokerInsertFailsAndStopsIfPortfoliosFail() {
    fake.on("insert_new_user", row("id", 2));
    fake.failOn("add_broker", "broker bad");
    fake.failOn("get_all_portfolios", "list bad");
    c.signUp("bob", "pw", Arrays.asList("X"));
    assertTrue(rv.events.contains("showMessageDialog(broker bad)"));
    assertEquals("showMessageDialog(list bad)", rv.last());
    assertFalse(rv.saw("openMainMenuLayout"));
  }

  @Test public void logoutClearsTheUserAndShowsLogin() {
    login();
    c.logout();
    assertNull(model.getUser());
    assertEquals("switchLayout(Login)", rv.last());
  }

  // --- navigation and queries ---

  @Test public void analyzePortfolioShowsTheComposition() {
    login();
    fake.on("get_portfolio_composition", row("stock_ticker", "AAPL", "stock_name", "Apple", "avg_price", 10.0,
            "total_quantity", 3.0, "last_transaction_date", Date.valueOf("2021-03-05")));
    c.analyzePortfolio("G");
    assertTrue(rv.events.contains("openPortfolioDetails(G, [[AAPL, Apple, 3.0, 10.0, 2021-03-05]])"));
    fake.failOn("get_portfolio_composition", "oops");
    c.analyzePortfolio("G");
    assertEquals("showMessageDialog(oops)", rv.last());
  }

  @Test public void requestCreatePortfolioPassesBrokerCommissions() {
    login();
    fake.on("get_brokers_for_user", row("broker_name", "Fidelity", "commission", 2.5));
    c.requestCreatePortfolio();
    assertEquals("requestCreatePortfolio({Fidelity=2.5})", rv.last());
    fake.failOn("get_brokers_for_user", "x");
    try { c.requestCreatePortfolio(); fail(); } catch (RuntimeException e) { assertTrue(e.getCause() instanceof SQLException); }
  }

  @Test public void goToMainMenuRefreshesAndClears() {
    login();
    c.goToMainMenu();
    assertTrue(rv.events.contains("openMainMenuLayout(ann, 1, [G])"));
    assertTrue(rv.saw("clearPortfolioDetailsPage") && rv.saw("clearAnalyzeStocksPage") && rv.saw("clearStockGraphProcessing"));
    rv.events.clear();
    fake.failOn("get_all_portfolios", "no");
    c.goToMainMenu();
    assertEquals("showMessageDialog(no)", rv.last());
  }

  @Test public void valueOnADateReportsTheNumberOrAPopup() {
    login();
    rv.returns.put("getDateInput", "2021-03-05");
    fake.on("get_portfolio_value_on_a_date", row("value", 777));
    c.getValueOnADate("G");
    assertTrue(rv.last().endsWith(", 777.0)") && rv.last().startsWith("showValueOnADate("));
    rv.returns.put("getDateInput", "2021-02-30");
    c.getValueOnADate("G");
    assertEquals("showWrongDateInputPopup()", rv.last());
    rv.returns.put("getDateInput", "2021-03-05");
    fake.failOn("get_portfolio_value_on_a_date", "sql");
    c.getValueOnADate("G");
    assertEquals("showMessageDialog(sql)", rv.last());
    rv.events.clear();
    rv.returns.put("getDateInput", null);
    c.getValueOnADate("G");
    assertTrue("cancelled dialog does nothing", rv.events.size() == 1 && rv.saw("getDateInput"));
  }

  @Test public void costBasisAndCompositionOnADate() {
    login();
    rv.returns.put("getDateInput", "2021-03-05");
    fake.on("get_portfolio_cost_basis", row("cost_basis", 321));
    fake.on("get_portfolio_composition", row("stock_ticker", "AAPL", "stock_name", "Apple", "avg_price", 1.0,
            "total_quantity", 1.0, "last_transaction_date", Date.valueOf("2021-03-05")));
    c.getCostBasis("G");
    assertTrue(rv.last().startsWith("showCostBasis(") && rv.last().endsWith(", 321.0)"));
    c.showComposition("G");
    assertEquals("showComposition([[AAPL, Apple, 1.0, 1.0, 2021-03-05]])", rv.last());
    rv.returns.put("getDateInput", "bad");
    c.getCostBasis("G");
    assertEquals("showWrongDateInputPopup()", rv.last());
    c.showComposition("G");
    assertEquals("showWrongDateInputPopup()", rv.last());
    rv.returns.put("getDateInput", "2021-03-05");
    fake.failOn("get_portfolio_cost_basis", "cb").failOn("get_portfolio_composition", "comp");
    c.getCostBasis("G");
    assertEquals("showMessageDialog(cb)", rv.last());
    c.showComposition("G");
    assertEquals("showMessageDialog(comp)", rv.last());
    rv.returns.put("getDateInput", null);
    rv.events.clear();
    c.getCostBasis("G");
    c.showComposition("G");
    assertEquals(2, rv.events.size()); // only the two getDateInput calls
  }

  @Test public void modifyPortfolioRequestListsHoldingsAndStocks() {
    login();
    fake.on("get_portfolio_composition", row("stock_ticker", "AAPL", "total_quantity", 3.0));
    fake.on("get_all_stocks", row("stock_ticker", "AAPL"), row("stock_ticker", "IBM"));
    c.requestModifyPortfolio("G");
    assertEquals("showModifyPortfolioPopup(G, {AAPL=3.0}, [AAPL, IBM])", rv.last());
    fake.failOn("get_all_stocks", "stocks");
    c.requestModifyPortfolio("G");
    assertEquals("showMessageDialog(stocks)", rv.last());
    fake.failOn("get_portfolio_composition", "comp");
    c.requestModifyPortfolio("G");
    assertEquals("showMessageDialog(comp)", rv.last());
  }

  @Test public void simpleViewRelays() {
    login();
    c.requestMoreStockInput();
    c.requestMoreStockInputForStrategy();
    c.packLayout();
    c.requestBrokersSelection();
    c.closeChooseBrokerPanel(Arrays.asList("A"));
    assertEquals(Arrays.asList("requestMoreStockInput()", "requestMoreStockInputForStrategy()", "packLayout()",
            "requestBrokerSelection()", "chooseBrokers([A])"), rv.events);
  }

  @Test public void addStrategyRequestOffersTheStrategyEnum() {
    login();
    fake.on("get_all_stocks", row("stock_ticker", "AAPL"));
    c.requestAddStrategy("G");
    assertEquals("requestAddStrategy(G, [AAPL], [Dollar Cost Averaging])", rv.last());
    fake.failOn("get_all_stocks", "x");
    c.requestAddStrategy("G");
    assertEquals("showMessageDialog(x)", rv.last());
  }

  @Test public void flexiblePortfolioRequest() {
    login();
    fake.on("get_all_stocks", row("stock_ticker", "AAPL"));
    c.requestCreateFlexiblePortfolioWithoutStrategy(Collections.singletonMap("Fidelity", 1.0));
    assertEquals("requestCreateFlexiblePortfolioWithoutStrategy([AAPL], {Fidelity=1.0})", rv.last());
    fake.failOn("get_all_stocks", "x");
    c.requestCreateFlexiblePortfolioWithoutStrategy(Collections.<String, Double>emptyMap());
    assertEquals("showMessageDialog(x)", rv.last());
  }

  // --- portfolio performance graph ---

  @Test public void graphRejectsBadOrFutureOrReversedDates() {
    login();
    String[][] bad = {{"x", "2021-03-05"}, {"2021-03-01", "y"}, {"2021-03-05", "2021-03-01"},
        {"2021-03-01", today(0)}, {today(1), today(2)}};
    for (String[] b : bad) {
      rv.events.clear();
      rv.returns.put("getStartEndDateInput", b);
      c.showGraph("G");
      assertTrue(Arrays.toString(b), rv.events.contains("showWrongDateInputPopup()"));
      assertFalse(rv.saw("showBarChart"));
    }
  }

  @Test public void graphIgnoresAWrongSizedInput() {
    login();
    rv.returns.put("getStartEndDateInput", new String[]{"2021-03-01"});
    c.showGraph("G");
    assertEquals(1, rv.events.size());
  }

  @Test public void graphPlotsAValidRange() {
    login();
    rv.returns.put("getStartEndDateInput", new String[]{"2021-03-01", "2021-03-03"});
    fake.on("get_portfolio_value_on_a_date", row("value", 100));
    c.showGraph("G");
    assertTrue(rv.last().startsWith("showBarChart(01 Mar 2021, 03 Mar 2021, G, "));
    fake.failOn("get_portfolio_value_on_a_date", "no data");
    c.showGraph("G");
    assertEquals("showMessageDialog(no data)", rv.last());
  }

  // --- saving a strategy (uses StrategyFactory) ---

  private void saveStrategy(String type, String amount, String comm, String start, String end, String freq,
                            List<String> stocks, List<String> weights) {
    c.saveStrategy("G", type, "plan", amount, comm, start, end, freq, stocks, weights);
  }

  private void strategyFixtures() {
    login();
    fake.on("get_portfolio_id", row("pid", 3));
    fake.on("insert_new_strategy", row("sid", 8));
    fake.on("get_max_available_stock_data_date", row("date", Date.valueOf("2030-01-01")));
  }

  @Test public void aValidStrategyIsSavedElementByElementThenRun() {
    strategyFixtures();
    saveStrategy("Dollar Cost Averaging", "1000", "5", "2021-01-04", "2021-03-01", "7",
            Arrays.asList("AAPL", "IBM"), Arrays.asList("60", "40"));
    assertEquals(Arrays.asList("insert_new_strategy_element(8, AAPL, 60.0)", "insert_new_strategy_element(8, IBM, 40.0)"),
            Arrays.asList(fake.callsTo("insert_new_strategy_element").toArray()));
    assertEquals(1, fake.callsTo("run_strategy").size());
    assertTrue(fake.callsTo("insert_new_strategy").get(0).startsWith("insert_new_strategy(plan, 3, 2021-01-04, 2021-03-01, 1000.0, 5.0, 7)"));
    assertTrue(rv.saw("closeAddStrategyPopup") && rv.saw("showAddStrategySuccessPopup"));
    assertTrue(rv.saw("showAddStrategyProcessing") && rv.saw("clearAddStrategyProcessing"));
  }

  @Test public void eachInvalidFieldMapsToItsOwnPopupAndNothingIsWritten() {
    strategyFixtures();
    List<String> s = Arrays.asList("AAPL");
    List<String> w = Arrays.asList("100");
    saveStrategy("Dollar Cost Averaging", "1000", "5", "bad", "", "7", s, w);
    saveStrategy("Dollar Cost Averaging", "1000", "5", "2021-01-04", "bad", "7", s, w);
    saveStrategy("Momentum", "1000", "5", "2021-01-04", "", "7", s, w);
    saveStrategy("Dollar Cost Averaging", "1000", "x", "2021-01-04", "", "7", s, w);
    saveStrategy("Dollar Cost Averaging", "x", "5", "2021-01-04", "", "7", s, w);
    saveStrategy("Dollar Cost Averaging", "1000", "5", "2021-01-04", "", "x", s, w);
    saveStrategy("Dollar Cost Averaging", "1000", "5", "2021-01-04", "", "7", s, Arrays.asList("50"));
    assertEquals(Arrays.asList("showWrongDateInputPopup()", "showWrongDateInputPopup()", "showWrongDateInputPopup()",
            "showIncorrectCommissionPopup()", "showIncorrectAmountPopup()", "showIncorrectFrequencyPopup()",
            "showIncorrectWeightPopup()"), rv.events);
    assertTrue(fake.callsTo("insert_new_strategy").isEmpty());
  }

  @Test public void strategyDatabaseFailuresAreShownAndStopTheSave() {
    strategyFixtures();
    List<String> s = Arrays.asList("AAPL");
    List<String> w = Arrays.asList("100");
    fake.failOn("get_portfolio_id", "pid");
    saveStrategy("Dollar Cost Averaging", "1", "1", "2021-01-04", "2021-02-01", "7", s, w);
    assertEquals("showMessageDialog(pid)", rv.last());
    fake.on("get_portfolio_id", row("pid", 3)).failOn("insert_new_strategy", "ins");
    saveStrategy("Dollar Cost Averaging", "1", "1", "2021-01-04", "2021-02-01", "7", s, w);
    assertEquals("showMessageDialog(ins)", rv.last());
    fake.on("insert_new_strategy", row("sid", 8)).failOn("insert_new_strategy_element", "el");
    saveStrategy("Dollar Cost Averaging", "1", "1", "2021-01-04", "2021-02-01", "7", s, w);
    assertEquals("showMessageDialog(el)", rv.events.get(rv.events.size() - 1));
    assertFalse(rv.saw("showAddStrategySuccessPopup"));
  }

  @Test public void aFailedRunIsShownButTheSaveStillReportsSuccessAsBefore() {
    // Characterises existing behaviour: runStrategy failure shows a message, then returns true.
    strategyFixtures();
    fake.failOn("run_strategy", "run failed");
    saveStrategy("Dollar Cost Averaging", "1", "1", "2021-01-04", "2021-02-01", "7",
            Arrays.asList("AAPL"), Arrays.asList("100"));
    assertTrue(rv.events.contains("showMessageDialog(run failed)"));
    assertTrue(rv.saw("showAddStrategySuccessPopup"));
  }

  // --- creating a flexible portfolio ---

  private void priceFixtures(double price) {
    fake.on("get_max_available_stock_data_date", row("date", Date.valueOf("2030-01-01")));
    fake.on("get_stock_data_for_date", row("close", price));
    fake.on("insert_new_portfolio", row("pid", 5));
  }

  @Test public void flexiblePortfolioIsCreatedWithOneBuyPerStock() {
    login();
    priceFixtures(50.0);
    c.createFlexiblePortfolioWithoutStrategy("New", Arrays.asList("AAPL", "IBM"), Arrays.asList("2", "3"),
            Arrays.asList("1.5", "0"), Arrays.asList("2021-03-05", "2021-03-04"));
    assertEquals(2, fake.callsTo("insert_new_transaction").size());
    assertEquals("insert_new_transaction(AAPL, 5, BUY, 2.0, 50.0, 2021-03-05, 1.5)", fake.callsTo("insert_new_transaction").get(0));
    assertTrue(rv.saw("closeAddFlexiblePortfolioWithoutStrategyPopup"));
    assertEquals("clearCreatePortfolioProcessing()", rv.last());
  }

  @Test public void flexiblePortfolioInputValidation() {
    login();
    priceFixtures(50.0);
    List<String> s = Arrays.asList("AAPL");
    c.createFlexiblePortfolioWithoutStrategy("N", s, Arrays.asList("1"), Arrays.asList("0"), Arrays.asList("bad"));
    c.createFlexiblePortfolioWithoutStrategy("N", s, Arrays.asList("1.5"), Arrays.asList("0"), Arrays.asList("2021-03-05"));
    c.createFlexiblePortfolioWithoutStrategy("N", s, Arrays.asList("1"), Arrays.asList("zz"), Arrays.asList("2021-03-05"));
    assertEquals(Arrays.asList("showWrongDateInputPopup()", "showIncorrectQuantityPopup()", "showIncorrectCommissionPopup()"), rv.events);
    assertTrue(fake.callsTo("insert_new_portfolio").isEmpty());
  }

  @Test public void flexiblePortfolioWithNoPriceOnTheDateCreatesNothing() {
    login();
    priceFixtures(0.0);
    c.createFlexiblePortfolioWithoutStrategy("N", Arrays.asList("AAPL"), Arrays.asList("1"), Arrays.asList("0"), Arrays.asList("2021-03-06"));
    assertTrue(rv.events.contains("showNoPriceOnDatePopup(AAPL)"));
    assertTrue(fake.callsTo("insert_new_portfolio").isEmpty());
    assertEquals("clearCreatePortfolioProcessing()", rv.last());
  }

  @Test public void flexiblePortfolioDatabaseErrorsAreShown() {
    login();
    priceFixtures(10.0);
    List<String> s = Arrays.asList("AAPL"), q = Arrays.asList("1"), cm = Arrays.asList("0"), d = Arrays.asList("2021-03-05");
    fake.failOn("get_stock_data_for_date", "price");
    c.createFlexiblePortfolioWithoutStrategy("N", s, q, cm, d);
    assertTrue(rv.events.contains("showMessageDialog(price)"));
    fake.on("get_stock_data_for_date", row("close", 10.0)).failOn("insert_new_portfolio", "port");
    c.createFlexiblePortfolioWithoutStrategy("N", s, q, cm, d);
    assertTrue(rv.events.contains("showMessageDialog(port)"));
    fake.on("insert_new_portfolio", row("pid", 5)).failOn("insert_new_transaction", "tx");
    c.createFlexiblePortfolioWithoutStrategy("N", s, q, cm, d);
    assertTrue(rv.events.contains("showMessageDialog(tx)"));
    fake.on("insert_new_transaction").failOn("get_all_portfolios", "list");
    c.createFlexiblePortfolioWithoutStrategy("N", s, q, cm, d);
    assertTrue(rv.events.contains("showMessageDialog(list)"));
  }

  // --- modify, delete, stock graph, profile ---

  @Test public void modifyPortfolioRecordsTheTransaction() {
    login();
    priceFixtures(20.0);
    fake.on("get_portfolio_id", row("pid", 5));
    c.modifyPortfolio("G", "AAPL", "4", "1", "SELL", "2021-03-05");
    assertEquals("insert_new_transaction(AAPL, 5, SELL, 4.0, 20.0, 2021-03-05, 1.0)", fake.callsTo("insert_new_transaction").get(0));
    assertTrue(rv.saw("closeModifyPortfolioPopup") && rv.saw("showModifyPortfolioSuccessPopup"));
  }

  @Test public void modifyPortfolioInputValidation() {
    login();
    c.modifyPortfolio("G", "AAPL", "x", "1", "BUY", "2021-03-05");
    c.modifyPortfolio("G", "AAPL", "1", "x", "BUY", "2021-03-05");
    c.modifyPortfolio("G", "AAPL", "1", "1", "BUY", "bad");
    assertEquals(Arrays.asList("showIncorrectQuantityPopup()", "showIncorrectCommissionPopup()", "showWrongDateInputPopup()"), rv.events);
  }

  @Test public void modifyPortfolioWithNoPriceAndWithDatabaseFailures() {
    login();
    priceFixtures(0.0);
    c.modifyPortfolio("G", "AAPL", "1", "1", "BUY", "2021-03-06");
    assertTrue(rv.events.contains("showNoPriceOnDatePopup(AAPL)"));
    priceFixtures(9.0);
    fake.failOn("get_max_available_stock_data_date", "exists");
    rv.events.clear();
    c.modifyPortfolio("G", "AAPL", "1", "1", "BUY", "2021-03-05");
    assertEquals(Arrays.asList("showModifyProcessing()", "showMessageDialog(exists)", "clearModifyProcessing()"), rv.events);
    priceFixtures(9.0);
    fake.on("get_stock_data_for_date", p -> Collections.singletonList(row("close", 9.0)));
    fake.failOn("get_portfolio_id", "pid");
    rv.events.clear();
    c.modifyPortfolio("G", "AAPL", "1", "1", "BUY", "2021-03-05");
    assertTrue(rv.events.contains("showMessageDialog(pid)"));
    fake.on("get_portfolio_id", row("pid", 5)).failOn("insert_new_transaction", "tx");
    rv.events.clear();
    c.modifyPortfolio("G", "AAPL", "1", "1", "BUY", "2021-03-05");
    assertTrue(rv.events.contains("showMessageDialog(tx)"));
    assertFalse(rv.saw("showModifyPortfolioSuccessPopup"));
  }

  @Test public void modifyPortfolioPriceLookupFailure() {
    login();
    priceFixtures(9.0);
    fake.failAfter("get_stock_data_for_date", 1, "price2"); // the exists-check passes, the price read fails
    c.modifyPortfolio("G", "AAPL", "1", "1", "BUY", "2021-03-05");
    assertTrue(rv.events.contains("showMessageDialog(price2)"));
    assertTrue(fake.callsTo("insert_new_transaction").isEmpty());
  }

  @Test public void deletePortfolioRefreshesTheList() {
    login();
    c.deletePortfolio("G");
    assertEquals(1, fake.callsTo("delete_portfolio").size());
    assertEquals("setPortfolios([G])", rv.last());
    fake.failOn("delete_portfolio", "del");
    c.deletePortfolio("G");
    assertEquals("showMessageDialog(del)", rv.last());
  }

  @Test public void stockGraph() {
    login();
    fake.on("get_stock_price_dates", row("date", Date.valueOf("2021-03-04"), "price", 10.0));
    c.showStocksGraph("AAPL", "2021-03-01", "2021-03-05");
    assertTrue(rv.saw("showStockGraphProcessing") && rv.saw("showStockBarChart"));
    rv.events.clear();
    c.showStocksGraph("AAPL", "bad", "2021-03-05");
    c.showStocksGraph("AAPL", "2021-03-01", "bad");
    assertEquals(Arrays.asList("showStockGraphProcessing()", "showWrongDateInputPopup()", "clearStockGraphProcessing()",
            "showStockGraphProcessing()", "showWrongDateInputPopup()", "clearStockGraphProcessing()"), rv.events);
    rv.events.clear();
    fake.failOn("get_stock_price_dates", "graph");
    c.showStocksGraph("AAPL", "2021-03-01", "2021-03-05");
    assertTrue(rv.events.contains("showMessageDialog(graph)") && rv.saw("clearStockGraphProcessing"));
  }

  @Test public void analyzeStocksAndProfile() {
    login();
    fake.on("get_all_stocks", row("stock_ticker", "AAPL"));
    fake.on("get_profile_details", row("nick_name", "n", "phone_number", "p", "password", "w"));
    c.analyzeStocks();
    assertEquals("showAnalyzeStocks([AAPL])", rv.last());
    c.requestUpdateProfile();
    assertEquals("requestUpdateProfile([n, p, w])", rv.last().replace("[[", "[").replace("]]", "]"));
    c.updateProfile("n", "p", "w");
    assertEquals("showMessageDialog(Update Profile Success)", rv.last());
    fake.failOn("get_all_stocks", "s").failOn("get_profile_details", "pd").failOn("update_profile_details", "up");
    c.analyzeStocks();
    assertEquals("showMessageDialog(s)", rv.last());
    c.requestUpdateProfile();
    assertEquals("showMessageDialog(pd)", rv.last());
    c.updateProfile("n", "p", "w");
    assertEquals("showMessageDialog(up)", rv.last());
  }

  // --- exit ---

  private static final class ExitTrapped extends SecurityException {
    final int status;
    ExitTrapped(int status) { this.status = status; }
  }

  @Test public void exitProgramCallsSystemExitZero() {
    SecurityManager old = System.getSecurityManager();
    System.setSecurityManager(new SecurityManager() {
      @Override public void checkPermission(Permission p) { }
      @Override public void checkExit(int status) { throw new ExitTrapped(status); }
    });
    try {
      c.exitProgram();
      fail("expected System.exit");
    } catch (ExitTrapped e) {
      assertEquals(0, e.status);
    } finally {
      System.setSecurityManager(old);
    }
  }
}
