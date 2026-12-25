package unit;

import static org.junit.Assert.*;

import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import models.StockDataModelImpl;
import models.StockModelImpl;
import models.Strategy;
import models.User;
import utils.ChartPlot;
import utils.ChartPlotCalculatorUtil;
import utils.DateFrequency;
import utils.DateRange;
import utils.DateRangeCalculatorUtil;
import utils.DateRangeType;

public class ModelsAndUtilsTest {
  private static Date d(String s) throws Exception { return new SimpleDateFormat("yyyy-MM-dd").parse(s); }

  @Test public void userExposesItsFields() {
    User u = new User("ann", 5);
    assertEquals("ann", u.getUserName());
    assertEquals(5, u.getUserId());
  }

  @Test public void strategyEnum() {
    assertEquals(Strategy.DOLLAR_COST_AVERAGING, Strategy.fromString("dollar cost averaging"));
    assertNull(Strategy.fromString("nope"));
    assertEquals("Dollar Cost Averaging", Strategy.DOLLAR_COST_AVERAGING.toString());
  }

  @Test public void stockModelBuilderAndDefaults() throws Exception {
    StockModelImpl s = StockModelImpl.getBuilder().stockTicker("T").stockName("N").exchangeName("E").ipoDate(d("2000-01-02")).build();
    assertEquals("T", s.getStockTicker());
    assertEquals("N", s.getStockName());
    assertEquals("E", s.getExchangeName());
    assertEquals(d("2000-01-02"), s.getIpoDate());
    assertEquals("Active", s.getStatus());
    assertEquals("Stock", s.getAssetType());
    StockModelImpl empty = StockModelImpl.getBuilder().build();
    assertEquals("", empty.getStockTicker());
    assertNull(empty.getIpoDate());
  }

  @Test public void stockDataModelHoldsEveryField() throws Exception {
    StockDataModelImpl m = new StockDataModelImpl("T", d("2021-01-04"), 1, 4, 0.5, 2, 7L);
    assertEquals("T", m.getTickerName());
    assertEquals(1.0, m.getOpenPrice(), 0);
    assertEquals(4.0, m.getHighPrice(), 0);
    assertEquals(0.5, m.getLowPrice(), 0);
    assertEquals(2.0, m.getClosePrice(), 0);
    assertEquals(7L, m.getQuantity());
    assertEquals(d("2021-01-04"), m.getDate());
  }

  @Test public void dateFrequencyLookup() {
    assertEquals(DateFrequency.WEEKLY, DateFrequency.getFrequency(1));
    assertEquals(DateFrequency.MONTHLY, DateFrequency.getFrequency(2));
    assertEquals(DateFrequency.YEARLY, DateFrequency.getFrequency(3));
    try { DateFrequency.getFrequency(9); fail(); } catch (IllegalArgumentException e) { assertEquals("Frequency not found", e.getMessage()); }
  }

  @Test public void dateRangeAndChartPlotHoldWhatTheyAreGiven() throws Exception {
    List<Date> dates = Arrays.asList(d("2021-01-04"));
    DateRange r = new DateRange(dates, DateRangeType.MONTHLY);
    assertSame(dates, r.getDateList());
    assertEquals(DateRangeType.MONTHLY, r.getDateRangeType());
    Map<String, Integer> plots = new LinkedHashMap<>();
    ChartPlot p = new ChartPlot(plots, 3, 2.5, DateRangeType.YEARLY);
    assertSame(plots, p.getPlots());
    assertEquals(3, p.getStart());
    assertEquals(2.5, p.getScale(), 0);
    assertEquals(DateRangeType.YEARLY, p.getDateRangeType());
    ChartPlot empty = new ChartPlot();
    assertTrue(empty.getPlots().isEmpty());
    assertEquals(DateRangeType.DAILY, empty.getDateRangeType());
    assertEquals(0, empty.getStart());
  }

  @Test public void dateLabelsDependOnTheRangeType() throws Exception {
    Date x = d("2021-03-05");
    assertEquals("05 Mar 2021", ChartPlotCalculatorUtil.getDateLabel(x, DateRangeType.DAILY));
    assertEquals("Mar 2021", ChartPlotCalculatorUtil.getDateLabel(x, DateRangeType.MONTHLY));
    assertEquals("Mar 2021", ChartPlotCalculatorUtil.getDateLabel(x, DateRangeType.YEARLY));
  }

  @Test public void chartScalesBarsBetweenLowestAndHighest() throws Exception {
    Map<Date, Double> m = new LinkedHashMap<>();
    m.put(d("2021-03-01"), 100.0);
    m.put(d("2021-03-02"), 0.0);          // no data -> bar of 0
    m.put(d("2021-03-03"), 248.0);
    ChartPlot p = ChartPlotCalculatorUtil.buildChartPlot(m, DateRangeType.DAILY, 50);
    // steps = (248-100)/48
    assertEquals(100, p.getStart());
    assertEquals(148.0 / 48, p.getScale(), 1e-9);
    assertEquals(Arrays.asList(1, 0, 49), Arrays.asList(p.getPlots().values().toArray()));
    assertEquals("01 Mar 2021", p.getPlots().keySet().iterator().next());
  }

  @Test public void chartWithFlatRangeUsesUnitSteps() throws Exception {
    Map<Date, Double> m = new LinkedHashMap<>();
    m.put(d("2021-03-01"), 105.0);
    m.put(d("2021-03-02"), 107.0);
    ChartPlot p = ChartPlotCalculatorUtil.buildChartPlot(m, DateRangeType.DAILY, 50);
    assertEquals(105, p.getStart());
    assertEquals(1.0, p.getScale(), 0);
    assertEquals(Arrays.asList(1, 3), Arrays.asList(p.getPlots().values().toArray()));
  }

  @Test public void chartWithNoDataIsAllZeroBars() throws Exception {
    Map<Date, Double> m = new LinkedHashMap<>();
    m.put(d("2021-03-01"), 0.0);
    ChartPlot p = ChartPlotCalculatorUtil.buildChartPlot(m, DateRangeType.DAILY, 50);
    assertEquals(0, p.getStart());
    assertEquals(0.0, p.getScale(), 0);
    assertEquals(Integer.valueOf(0), p.getPlots().values().iterator().next());
  }

  // --- DateRangeCalculatorUtil: one span per branch, then the weekend rule ---

  private static DateRange range(String a, String b) throws Exception {
    return DateRangeCalculatorUtil.getDateRange(d(a), d(b));
  }

  private static String label(Date x) { return new SimpleDateFormat("yyyy-MM-dd").format(x); }

  private static List<String> labels(DateRange r) {
    List<String> out = new java.util.ArrayList<>();
    for (Date x : r.getDateList()) out.add(label(x));
    return out;
  }

  private static void check(DateRange r, DateRangeType type, int n, String first, String last) {
    assertEquals(type, r.getDateRangeType());
    List<String> l = labels(r);
    assertEquals(n, l.size());
    assertEquals(first, l.get(0));
    assertEquals(last, l.get(n - 1));
  }

  @Test public void aSingleDayIsOneDailyPoint() throws Exception {
    check(range("2021-03-03", "2021-03-03"), DateRangeType.DAILY, 1, "2021-03-03", "2021-03-03");
  }

  @Test public void upToThirtyDaysGivesOnePointPerDayAndWeekendsMoveBackToFriday() throws Exception {
    // Mar 6 (Sat) and Mar 7 (Sun) 2021 both become Fri Mar 5
    assertEquals(Arrays.asList("2021-03-01", "2021-03-02", "2021-03-03", "2021-03-04", "2021-03-05",
            "2021-03-05", "2021-03-05", "2021-03-08", "2021-03-09", "2021-03-10"),
            labels(range("2021-03-01", "2021-03-10")));
  }

  @Test public void aSaturdayToSundayRangeIsTwoCopiesOfFriday() throws Exception {
    assertEquals(Arrays.asList("2021-03-05", "2021-03-05"), labels(range("2021-03-06", "2021-03-07")));
  }

  @Test public void thirtyOneDaysUnderFiveWeeksSamplesEveryOtherDay() throws Exception {
    check(range("2021-03-01", "2021-03-31"), DateRangeType.DAILY, 15, "2021-03-02", "2021-03-30");
  }

  @Test public void fiveToThirtyWeeksIsWeeklyFridaysPlusTheEndDate() throws Exception {
    // when the end date is not a Friday it is appended, and a weekend end moves back to Friday: a duplicate
    assertEquals(Arrays.asList("2021-03-05", "2021-03-12", "2021-03-19", "2021-03-26", "2021-04-02",
            "2021-04-09", "2021-04-09"), labels(range("2021-03-01", "2021-04-10")));
    check(range("2021-01-04", "2021-03-26"), DateRangeType.DAILY, 12, "2021-01-08", "2021-03-26");
  }

  @Test public void underFiveWeeksOfFridaysStaysDaily() throws Exception {
    check(range("2021-01-04", "2021-02-12"), DateRangeType.DAILY, 6, "2021-01-08", "2021-02-12");
  }

  @Test public void fiveToThirtyMonthsIsMonthEnds() throws Exception {
    DateRange r = range("2021-01-04", "2021-09-30");
    assertEquals(Arrays.asList("2021-01-29", "2021-02-26", "2021-03-31", "2021-04-30", "2021-05-31",
            "2021-06-30", "2021-07-30", "2021-09-30"), labels(r));
    assertEquals(DateRangeType.MONTHLY, r.getDateRangeType());
  }

  @Test public void overThirtyMonthsSamplesEveryOtherMonthEnd() throws Exception {
    check(range("2018-01-01", "2021-12-31"), DateRangeType.MONTHLY, 24, "2018-02-28", "2021-12-31");
  }

  @Test public void fiveToThirtyYearsIsYearEndsPlusTheEndDate() throws Exception {
    check(range("2010-06-01", "2021-06-01"), DateRangeType.YEARLY, 12, "2010-12-31", "2021-06-01");
  }

  @Test public void overThirtyYearsSamplesEveryOtherYear() throws Exception {
    check(range("1980-01-01", "2021-06-01"), DateRangeType.YEARLY, 21, "1981-12-31", "2021-06-01");
  }

  @Test public void overSixtyYearsSamplesEveryThirdYear() throws Exception {
    check(range("1950-01-01", "2021-06-01"), DateRangeType.YEARLY, 24, "1952-12-31", "2021-06-01");
  }

  @Test public void overOneHundredTwentyYearsSamplesEveryFourthYear() throws Exception {
    check(range("1890-01-01", "2021-06-01"), DateRangeType.YEARLY, 33, "1893-12-29", "2021-06-01");
  }

  @Test public void dateConverterReformatsOrReturnsEmpty() {
    assertEquals("05/03/2021", DateRangeCalculatorUtil.dateConverter("2021-03-05", "yyyy-MM-dd", "dd/MM/yyyy"));
    assertEquals("", DateRangeCalculatorUtil.dateConverter("garbage", "yyyy-MM-dd", "dd/MM/yyyy"));
  }
}
