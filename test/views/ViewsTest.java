package views;

import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.lang.reflect.Proxy;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

import org.jdatepicker.impl.JDatePickerImpl;
import org.jdatepicker.DateModel;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import controller.Features;
import models.Strategy;
import utils.ChartPlot;
import utils.DateRangeType;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Drives the real window: types into its fields, clicks its buttons and checks what reaches the
 * controller. Needs a display, so test/swing.sh runs it under a virtual one.
 */
public class ViewsTest {
  private final List<String> calls = new ArrayList<>();
  private HomeView view;

  private final Features features = (Features) Proxy.newProxyInstance(
          getClass().getClassLoader(), new Class<?>[]{Features.class}, (proxy, method, args) -> {
            if (!method.getName().equals("packLayout")) {
              String text = args == null ? "[]" : Arrays.deepToString(args);
              calls.add(method.getName() + "(" + text.substring(1, text.length() - 1) + ")");
            }
            return null;
          });

  @Before public void open() throws Exception {
    ui(() -> {
      view = new HomeView();
      view.addFeatures(features);
      view.setBrokers(Arrays.asList("Fidelity", "Schwab"));
    });
  }

  @After public void dispose() throws Exception {
    ui(() -> {
      for (Window window : Window.getWindows()) {
        window.dispose();
      }
    });
  }

  private interface Action {
    void run() throws Exception;
  }

  /** Run on the Swing thread and bring any failure back to the test thread. */
  private static void ui(Action action) throws Exception {
    Throwable[] failure = {null};
    SwingUtilities.invokeAndWait(() -> {
      try {
        action.run();
      } catch (Throwable t) {
        failure[0] = t;
      }
    });
    if (failure[0] != null) {
      throw new AssertionError(failure[0]);
    }
  }

  /** Run {@code open}, act on the dialog it shows, then close it. Works for modal dialogs too. */
  private static void inDialog(Action open, Consumer<JDialog> act) throws Exception {
    Throwable[] failure = {null};
    boolean[] seen = {false};
    ui(() -> {
      Timer timer = new Timer(20, null);
      timer.addActionListener(e -> {
        for (Window window : Window.getWindows()) {
          if (!seen[0] && window instanceof JDialog && window.isShowing()) {
            seen[0] = true;
            timer.stop();
            try {
              act.accept((JDialog) window);
            } catch (Throwable t) {
              failure[0] = t;
            } finally {
              window.dispose();
            }
          }
        }
      });
      timer.start();
      open.run();
    });
    for (int i = 0; i < 100 && !seen[0]; i++) {
      Thread.sleep(20);
    }
    ui(() -> { });
    assertTrue("no dialog appeared", seen[0]);
    if (failure[0] != null) {
      throw new AssertionError(failure[0]);
    }
  }

  private static <T> List<T> all(Container root, Class<T> type) {
    List<T> found = new ArrayList<>();
    for (Component child : root.getComponents()) {
      if (type.isInstance(child)) {
        found.add(type.cast(child));
      }
      if (child instanceof Container) {
        found.addAll(all((Container) child, type));
      }
    }
    return found;
  }

  private <T> T panel(Class<T> type) {
    return all(view.getContentPane(), type).get(0);
  }

  /** Plain text fields only: a date picker carries a formatted one of its own. */
  private static List<JTextField> fields(Container root) {
    List<JTextField> plain = new ArrayList<>();
    for (JTextField field : all(root, JTextField.class)) {
      if (field.getClass() == JTextField.class) {
        plain.add(field);
      }
    }
    return plain;
  }

  private static void click(Container root, String text) {
    for (JButton button : all(root, JButton.class)) {
      if (text.equals(button.getText())) {
        button.doClick(0);
        return;
      }
    }
    throw new AssertionError("no button " + text);
  }

  private static String labels(Container root) {
    StringBuilder text = new StringBuilder();
    for (JLabel label : all(root, JLabel.class)) {
      text.append(label.getText()).append('\n');
    }
    return text.toString();
  }

  private static Date date(String day) {
    try {
      return new SimpleDateFormat("yyyy-MM-dd").parse(day);
    } catch (java.text.ParseException e) {
      throw new IllegalArgumentException(e);
    }
  }

  @SuppressWarnings("unchecked")
  private static void pick(JDatePickerImpl picker, String day) {
    ((DateModel<Date>) picker.getModel()).setValue(date(day));
  }

  private static void answer(JDialog dialog, int option) {
    all(dialog.getContentPane(), JOptionPane.class).get(0).setValue(option);
  }

  private static String popup(Action open) throws Exception {
    String[] message = {null};
    inDialog(open, dialog -> {
      JOptionPane pane = all(dialog.getContentPane(), JOptionPane.class).get(0);
      message[0] = pane.getMessage().toString();
      pane.setValue(JOptionPane.OK_OPTION);
    });
    return message[0];
  }

  private static ChartPlot chart() {
    Map<String, Integer> plots = new LinkedHashMap<>();
    plots.put("04 Mar 2024", 2);
    plots.put("05 Mar 2024", 4);
    return new ChartPlot(plots, 10, 1.5, DateRangeType.DAILY);
  }

  @Test public void loginAndSignUpSendWhatWasTyped() throws Exception {
    LoginPanel login = panel(LoginPanel.class);
    List<JTextField> typed = fields(login);
    ui(() -> {
      typed.get(0).setText("ann");
      typed.get(1).setText("secret");
      typed.get(2).setText("bob");
      typed.get(3).setText("hunter2");
      click(login, "Login");
      click(login, "Exit");
      click(login, "Select Brokers");
    });
    assertEquals(Arrays.asList("login(ann, secret)", "exitProgram()", "requestBrokersSelection()"), calls);
    assertEquals("Select at least one brokerage firm to link account with",
            popup(() -> click(login, "Create Account")));

    calls.clear();
    inDialog(view::requestBrokerSelection, dialog -> {
      all(dialog.getContentPane(), JCheckBox.class).get(1).setSelected(true);
      click(dialog.getContentPane(), "Save");
      view.chooseBrokers(Collections.singletonList("Schwab"));
    });
    ui(() -> click(login, "Create Account"));
    assertEquals(Arrays.asList("closeChooseBrokerPanel([Schwab])", "signUp(bob, hunter2, [Schwab])"), calls);

    ui(view::clearLoginPageInputs);
    for (JTextField field : typed) {
      assertEquals("", field.getText());
    }
  }

  @Test public void mainMenuButtonsNameTheirPortfolio() throws Exception {
    ui(() -> view.openMainMenuLayout("ann", 1, Arrays.asList("G", "H")));
    MainMenuPanel menu = panel(MainMenuPanel.class);
    assertTrue(labels(menu).contains("Welcome ann"));
    PortfolioItemPanel second = all(menu, PortfolioItemPanel.class).get(1);
    ui(() -> {
      for (String button : new String[]{"Analyze", "Modify", "Add Strategy", "Delete"}) {
        click(second, button);
      }
      for (String button : new String[]{"Update Profile", "Create Portfolio", "Analyze Stocks", "Logout"}) {
        click(menu, button);
      }
    });
    assertEquals(Arrays.asList("analyzePortfolio(H)", "requestModifyPortfolio(H)", "requestAddStrategy(H)",
            "deletePortfolio(H)", "requestUpdateProfile()", "requestCreatePortfolio()", "analyzeStocks()",
            "logout()"), calls);
    ui(() -> view.setPortfolios(Collections.singletonList("I")));
    assertEquals(1, all(menu, PortfolioItemPanel.class).size());
    ui(() -> view.switchLayout("Login"));
    assertTrue(panel(LoginPanel.class).isVisible());
  }

  @Test public void portfolioDetailsShowsResultsAndAsksForMore() throws Exception {
    List<String> row = Arrays.asList("AAA", "Alpha", "5.0", "100.0", "2024-03-04");
    ui(() -> view.openPortfolioDetails("G", Collections.singletonList(row)));
    PortfolioDetailsPanel details = panel(PortfolioDetailsPanel.class);
    JTable table = all(details, JTable.class).get(0);
    assertEquals("100.0", table.getValueAt(1, 3));
    ui(() -> {
      for (String button : new String[]{"Show Composition", "Show Performance", "Show Cost Basis",
          "Get Value on a Date", "Back"}) {
        click(details, button);
      }
    });
    assertEquals(Arrays.asList("showComposition(G)", "showGraph(G)", "getCostBasis(G)",
            "getValueOnADate(G)", "goToMainMenu()"), calls);

    ui(() -> view.showValueOnADate(date("2024-03-01"), 123.45));
    assertTrue(labels(details).contains("Value of the portfolio as of 2024-03-01 is 123.450000"));
    ui(() -> view.showCostBasis(date("2024-03-01"), 37.52));
    assertTrue(labels(details).contains("Cost Basis of the portfolio as of 2024-03-01 is 37.520000"));
    ui(() -> view.showComposition(Collections.emptyList()));
    assertEquals("Ticker Symbol", all(details, JTable.class).get(0).getValueAt(0, 0));
    ui(() -> view.showBarChart("04 Mar 2024", "05 Mar 2024", "G", chart()));
    assertTrue(labels(details).contains("05 Mar 2024"));
    assertTrue(labels(details).contains("USD10"));
    ui(view::clearPortfolioDetailsPage);
  }

  @Test public void stockAnalysisSendsTheStockAndBothDates() throws Exception {
    ui(() -> view.showAnalyzeStocks(Arrays.asList("AAA", "BBB")));
    StockDetailsPanel stocks = panel(StockDetailsPanel.class);
    List<JDatePickerImpl> pickers = all(stocks, JDatePickerImpl.class);
    ui(() -> {
      click(stocks, "Show Graph");
      pick(pickers.get(0), "2024-03-04");
      pick(pickers.get(1), "2024-03-08");
      all(stocks, JComboBox.class).get(0).setSelectedItem("BBB");
      click(stocks, "Show Graph");
      click(stocks, "Back");
    });
    assertEquals(Arrays.asList("showStocksGraph(AAA, , )",
            "showStocksGraph(BBB, 2024-03-04, 2024-03-08)", "goToMainMenu()"), calls);
    ui(view::showStockGraphProcessing);
    assertTrue(labels(stocks).contains("Processing...Please wait"));
    ui(view::clearStockGraphProcessing);
    assertTrue(labels(stocks).contains("Select a stock to view its performance"));
    ui(() -> view.showStockBarChart(chart()));
    assertTrue(labels(stocks).contains("05 Mar 2024"));
    ui(view::clearAnalyzeStocksPage);
  }

  @Test public void theProfilePageNeverShowsAPassword() throws Exception {
    ui(() -> view.requestUpdateProfile(new String[]{"Annie", "555"}));
    ProfilePanel profile = panel(ProfilePanel.class);
    List<JTextField> typed = fields(profile);
    assertEquals("Annie", typed.get(0).getText());
    assertEquals("", typed.get(2).getText());
    ui(() -> {
      click(profile, "Save");
      click(profile, "Back");
    });
    assertEquals(Arrays.asList("updateProfile(Annie, 555, )", "goToMainMenu()"), calls);
  }

  @Test public void theCreatePortfolioFormCollectsEveryRow() throws Exception {
    Map<String, Double> brokers = new LinkedHashMap<>();
    brokers.put("Fidelity", 9.0);
    brokers.put("Schwab", 5.0);
    ui(() -> view.requestCreatePortfolio(brokers));
    assertEquals(Collections.singletonList(
            "requestCreateFlexiblePortfolioWithoutStrategy({Fidelity=9.0, Schwab=5.0})"), calls);
    ui(() -> view.requestMoreStockInput()); // nothing open yet, so nothing happens
    calls.clear();

    inDialog(() -> view.requestCreateFlexiblePortfolioWithoutStrategy(
            new ArrayList<>(Arrays.asList("BBB", "AAA")), brokers), dialog -> {
      Container form = dialog.getContentPane();
      click(form, "Add another Stock");
      view.requestMoreStockInput();
      List<StockItemPanel> rows = all(form, StockItemPanel.class);
      assertEquals(2, rows.size());
      List<JTextField> typed = fields(form); // name, then quantity and commission per row
      typed.get(0).setText("G");
      typed.get(1).setText("3");
      typed.get(3).setText("4");
      all(rows.get(1), JComboBox.class).get(1).setSelectedItem("Schwab");
      pick(all(rows.get(0), JDatePickerImpl.class).get(0), "2024-03-04");
      view.showCreatePortfolioProcessing();
      assertTrue(labels(form).contains("Processing...Please wait"));
      view.clearCreatePortfolioProcessing();
      click(form, "Create Portfolio");
      view.closeAddFlexiblePortfolioWithoutStrategyPopup(Collections.singletonList("G"));
    });
    assertEquals(Arrays.asList("requestMoreStockInput()",
            "createFlexiblePortfolioWithoutStrategy(G, [AAA, AAA], [3, 4], [9.0, 5.0], [2024-03-04, ])"),
            calls);
    assertEquals(1, all(panel(MainMenuPanel.class), PortfolioItemPanel.class).size());
  }

  @Test public void theStrategyFormSendsABlankEndDateAsBlank() throws Exception {
    inDialog(() -> view.requestAddStrategy("G", new ArrayList<>(Arrays.asList("BBB", "AAA")),
            Collections.singletonList(Strategy.DOLLAR_COST_AVERAGING)), dialog -> {
      Container form = dialog.getContentPane();
      click(form, "Add another Stock");
      view.requestMoreStockInputForStrategy();
      List<JTextField> typed = fields(form); // name, amount, commission, frequency, then weights
      typed.get(0).setText("monthly");
      typed.get(1).setText("500");
      typed.get(3).setText("30");
      typed.get(4).setText("60");
      typed.get(5).setText("40");
      pick(all(form, JDatePickerImpl.class).get(0), "2024-03-04");
      view.showAddStrategyProcessing();
      assertTrue(labels(form).contains("Processing...Please wait"));
      view.clearAddStrategyProcessing();
      click(form, "Save Strategy");
      pick(all(form, JDatePickerImpl.class).get(1), "2024-03-08");
      click(form, "Save Strategy");
      view.closeAddStrategyPopup();
    });
    assertEquals(Arrays.asList("requestMoreStockInputForStrategy()",
            "saveStrategy(G, Dollar Cost Averaging, monthly, 500, 0, 2024-03-04, , 30, [AAA, AAA], [60, 40])",
            "saveStrategy(G, Dollar Cost Averaging, monthly, 500, 0, 2024-03-04, 2024-03-08, 30, [AAA, AAA], [60, 40])"),
            calls);
  }

  @Test public void theModifyFormSendsTheChosenSideAndDate() throws Exception {
    inDialog(() -> view.showModifyPortfolioPopup("G", Collections.singletonMap("AAA", 5.0),
            new ArrayList<>(Arrays.asList("BBB", "AAA"))), dialog -> {
      Container form = dialog.getContentPane();
      assertEquals("5.0", all(form, JTable.class).get(0).getValueAt(1, 1));
      click(form, "Save");
      all(form, JComboBox.class).get(0).setSelectedItem("SELL");
      fields(form).get(0).setText("2");
      pick(all(form, JDatePickerImpl.class).get(0), "2024-03-04");
      view.showModifyProcessing();
      assertTrue(labels(form).contains("Processing...Please wait"));
      view.clearModifyProcessing();
      click(form, "Save");
      view.closeModifyPortfolioPopup();
    });
    assertEquals(Arrays.asList("modifyPortfolio(G, AAA, , 0, BUY, )",
            "modifyPortfolio(G, AAA, 2, 0, SELL, 2024-03-04)"), calls);
  }

  private void pickInPrompt(JDialog dialog, int option, String... days) {
    List<JDatePickerImpl> pickers = all(dialog.getContentPane(), JDatePickerImpl.class);
    for (int i = 0; i < days.length; i++) {
      pick(pickers.get(i), days[i]);
    }
    answer(dialog, option);
  }

  @Test public void datePromptsReturnThePickedDatesOrNothing() throws Exception {
    String[] one = new String[1];
    String[][] two = new String[1][];
    inDialog(() -> one[0] = view.getDateInput(),
            d -> pickInPrompt(d, JOptionPane.OK_OPTION, "2024-03-04"));
    assertEquals("2024-03-04", one[0]);
    inDialog(() -> one[0] = view.getDateInput(),
            d -> pickInPrompt(d, JOptionPane.CANCEL_OPTION, "2024-03-04"));
    assertNull(one[0]);
    inDialog(() -> two[0] = view.getStartEndDateInput(),
            d -> pickInPrompt(d, JOptionPane.OK_OPTION, "2024-03-04", "2024-03-08"));
    assertEquals(Arrays.asList("2024-03-04", "2024-03-08"), Arrays.asList(two[0]));
    inDialog(() -> two[0] = view.getStartEndDateInput(),
            d -> pickInPrompt(d, JOptionPane.CANCEL_OPTION));
    assertEquals(0, two[0].length);
  }

  @Test public void pickedDatesSurviveANonEnglishLocale() throws Exception {
    Locale before = Locale.getDefault();
    Locale.setDefault(Locale.FRANCE);
    try {
      String[] picked = new String[1];
      inDialog(() -> picked[0] = view.getDateInput(),
              d -> pickInPrompt(d, JOptionPane.OK_OPTION, "2024-03-04"));
      assertEquals("2024-03-04", picked[0]);
    } finally {
      Locale.setDefault(before);
    }
  }

  @Test public void popupsSayWhatWentWrong() throws Exception {
    assertEquals("No user found. You might want to create a new user", popup(view::showNoUserFoundPrompt));
    assertEquals("Portfolio modified successfully", popup(view::showModifyPortfolioSuccessPopup));
    assertEquals("Strategy added successfully", popup(view::showAddStrategySuccessPopup));
    assertEquals("Incorrect date input. Please try again.", popup(view::showWrongDateInputPopup));
    assertEquals("Incorrect Quantity input, please try again.", popup(view::showIncorrectQuantityPopup));
    assertEquals("Please make sure stock weightage sums to exactly 100", popup(view::showIncorrectWeightPopup));
    assertEquals("Incorrect commission input, please try again.", popup(view::showIncorrectCommissionPopup));
    assertEquals("Incorrect amount input, please try again.", popup(view::showIncorrectAmountPopup));
    assertEquals("Incorrect frequency input, please try again.", popup(view::showIncorrectFrequencyPopup));
    assertEquals("No price found on the given date for stock - AAA, please input correct date.",
            popup(() -> view.showNoPriceOnDatePopup("AAA")));
    assertEquals("boom", popup(() -> view.showMessageDialog("boom")));
    inDialog(view::showProcessingPopup, dialog -> {
      assertTrue(labels(dialog.getContentPane()).contains("Processing...Please wait"));
      view.closeProcessingPopup();
    });
    ui(view::packLayout);
  }
}
