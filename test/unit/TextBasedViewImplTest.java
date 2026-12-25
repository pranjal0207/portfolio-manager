package unit;

import static org.junit.Assert.*;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;

import utils.ChartPlot;
import utils.DateRangeType;
import views.TextBasedViewImpl;

/** Menu text goes to one stream, action text to another; each test asserts both streams. */
public class TextBasedViewImplTest {
  private ByteArrayOutputStream action;
  private ByteArrayOutputStream menu;
  private TextBasedViewImpl v;

  @Before public void setUp() {
    action = new ByteArrayOutputStream();
    menu = new ByteArrayOutputStream();
    v = new TextBasedViewImpl(new PrintStream(action), new PrintStream(menu));
  }

  private String a() { return action.toString().replace("\r", ""); }
  private String m() { return menu.toString().replace("\r", ""); }

  @Test public void menusGoToTheMenuStream() {
    v.showWelcomeDialog();
    assertEquals("Hello!\nSelect one of the three options\n[1] Create User\n[2] Login User\n[3] Quit\n", m());
    assertEquals("", a());
  }

  @Test public void everyMenuPromptWritesExactlyItsTextToTheMenuStream() {
    v.showCreateUserDialog();
    v.showMainMenu();
    v.showAddPortfolioNamePrompt();
    v.showAddPortfolioOptions();
    v.showTotalNumberOfStocksToBeAddedPrompt();
    v.showEnterStockTickerPrompt();
    v.showEnterQuantityPrompt();
    v.showEnterCommissionPrompt();
    v.showEnterFilePathPrompt();
    v.welcomeUserPrompt("ann", 3);
    v.showEnterUserIDDialog();
    v.showEnterDatePrompt();
    v.showDifferentAddPortfolioTypeOptions();
    v.showRangeStart();
    v.showRangeEnd();
    String out = m();
    for (String expected : new String[]{"Enter User Name", "[8] Logout", "Enter portfolio name", "[2] Load data from XML file",
        "Enter number of stock entries", "Enter ticker symbol", "Enter quantity in whole number", "Enter commission",
        "Enter file Name with its extension.", "Welcome ann (userId: 3)", "Enter userId to login to",
        "Enter date (YYYY-MM-dd format)", "[2] Inflexible Portfolio", "For start of the range", "For end of the range"}) {
      assertTrue("missing: " + expected, out.contains(expected));
    }
    assertEquals("", a());
  }

  @Test public void messagesGoToTheActionStream() {
    v.showNoPortfoliosPrompt();
    v.noSpecialCharactersAllowedPrompt();
    v.showNoDataFoundForDatePrompt();
    v.savePortfolioSuccessMessage("/tmp/p.xml");
    v.showWrongInputDialog();
    v.showPortfolioNameAlreadyExistsPrompt();
    v.showNoDataAvailableForOneOrMoreStockForTheDataEntered();
    v.showNoUserFoundPrompt();
    v.showInitializationFailedPrompt();
    v.showPortfolioAddSuccessMessage("Growth");
    v.showAbortingPrompt();
    v.showLoginSuccessPrompt();
    v.showUserCreateSuccessPrompt();
    v.showDBStoreErrorMessage();
    v.showSavePortfolioErrorMessage("Growth");
    v.showUploadPortfolioByXMLError();
    v.showPortfolioModifySuccessMessage();
    v.showDateCannotBeInFutureDialog();
    v.showInvalidTransactionAsQuantityNegative();
    v.showInputFileViolatesPortfolioConstraints();
    v.showEndDateCannotBeBeforeStartDate();
    String out = a();
    for (String expected : new String[]{"No portfolios found", "No special character allowed.", "No data found for the date.",
        "Saved portfolio at path : /tmp/p.xml", "Wrong input entered, try again!", "Portfolio Name already exists.",
        "No data available for one or more stocks", "No user found!", "Failed to initialize the program.",
        "Growth added successfully", "Aborting operation", "Log In Success", "User create success",
        "Entered data could not be stored.", "Growth could not be saved.", "Error uploading XML file",
        "Portfolio modified successfully.", "Date cannot be in future.", "resultant quantity for the stock turns out to be negative",
        "Input file violates portfolio constraints.", "End date cannot be before start date."}) {
      assertTrue("missing: " + expected, out.contains(expected));
    }
    assertEquals("", m());
  }

  @Test public void valueAndCostBasisPrintTheDateAndNumber() throws Exception {
    Date d = new SimpleDateFormat("yyyy-MM-dd").parse("2021-03-05");
    v.showPortfolioValueForDate(d, 123.5);
    v.showCostBasisForPortfolio(d, 99.0);
    assertEquals("Portfolio value for 2021-03-05 as of close is 123.5\nPortfolio cost basis for 2021-03-05 is 99.0\n", a());
  }

  @Test public void selectPortfolioPromptNumbersFromOne() {
    v.showSelectPortfolioPrompt(Arrays.asList("A", "B"));
    assertEquals("Select a portfolio using Id no. from below:\n1. A\n2. B\n", m());
  }

  @Test public void portfolioDetailsPrintsAHeaderAndOneRowPerHolding() {
    List<List<String>> rows = Arrays.asList(Arrays.asList("AAPL", "Apple", "5.0", "100.0", "2021-03-05"));
    v.showPortfolioDetails("Growth", rows);
    String out = a();
    assertTrue(out.startsWith("Portfolio Details:\nPortfolio Name: Growth\n"));
    assertTrue(out.contains("Ticker Symbol Name"));
    assertTrue(out.contains("AAPL"));
    assertTrue(out.contains("2021-03-05"));
    assertTrue(out.endsWith("\n\n"));
  }

  @Test public void barChartDrawsAsterisksAndTheScale() {
    Map<String, Integer> plots = new LinkedHashMap<>();
    plots.put("Mar 2021", 3);
    plots.put("Apr 2021", 0);
    v.showBarChart("2021-03-01", "2021-04-30", "Growth", new ChartPlot(plots, 100, 2.5, DateRangeType.MONTHLY));
    String out = a();
    assertTrue(out.startsWith("Performance of portfolio Growth from 2021-03-01 to 2021-04-30\n"));
    assertTrue(out.contains("Mar 2021  : ***\n"));
    assertTrue(out.contains("Apr 2021  : \n"));
    assertTrue(out.contains("Relative scale: First * = 100 and following * = 2.5\n"));
  }

  @Test public void printAndAddToAppendableAppendsANewline() {
    v.printAndAddToAppendable("x");
    assertEquals("x\n", a());
  }
}
