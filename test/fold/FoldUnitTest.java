package fold;

import static org.junit.Assert.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

/** Example-based tests of the fold, plus a short run of the existing property harness. */
public class FoldUnitTest {
  private static Tx buy(String d, String q, String p, String c) { return Tx.of(Tx.Type.BUY, "AAA", d, q, p, c); }
  private static Tx sell(String d, String q, String p) { return Tx.of(Tx.Type.SELL, "AAA", d, q, p, "0"); }
  private static final LocalDate TODAY = LocalDate.of(2024, 3, 1);

  @Test public void averageCostSurvivesAPartialSell() {
    // the case-study example: buy 10 at 100, sell 5 at 200: five shares remain at average cost 100, not 0
    Position p = Position.ZERO.after(Collections.singletonList(buy("2024-01-02", "10", "100", "0")));
    p = p.after(Collections.singletonList(sell("2024-01-03", "5", "200")));
    assertEquals(0, new BigDecimal("5").compareTo(p.quantity));
    assertEquals(0, new BigDecimal("500").compareTo(p.costBasis));
    assertEquals(0, new BigDecimal("100").compareTo(p.averagePrice()));
  }

  @Test public void commissionOnABuyEntersTheBasisButSellCommissionDoesNot() {
    Position p = Position.ZERO.after(Arrays.asList(
            buy("2024-01-02", "10", "100", "10"), Tx.of(Tx.Type.SELL, "AAA", "2024-01-02", "5", "100", "99")));
    assertEquals(0, new BigDecimal("505").compareTo(p.costBasis)); // (1000+10) * 5/10
  }

  @Test public void sellingEverythingZeroesTheBasisAndAverage() {
    Position p = Position.ZERO.after(Arrays.asList(buy("2024-01-02", "3", "10", "1"), sell("2024-01-02", "3", "11")));
    assertEquals(Position.ZERO, p);
    assertEquals(BigDecimal.ZERO, p.averagePrice());
  }

  @Test public void rowOrderWithinADayDoesNotMatter() {
    Tx b = buy("2024-01-02", "4", "10", "0");
    Tx s = sell("2024-01-02", "4", "10");
    assertEquals(Position.ZERO.after(Arrays.asList(b, s)), Position.ZERO.after(Arrays.asList(s, b)));
  }

  @Test(expected = IllegalArgumentException.class)
  public void sellingMoreThanHeldIsRejected() {
    Position.ZERO.after(Collections.singletonList(sell("2024-01-02", "1", "10")));
  }

  @Test public void positionEqualityHashAndToString() {
    Position a = Position.ZERO.after(Collections.singletonList(buy("2024-01-02", "1.0", "10", "0")));
    Position b = Position.ZERO.after(Collections.singletonList(buy("2024-01-02", "1.00", "10", "0")));
    assertEquals(a, b);
    assertEquals(a.hashCode(), b.hashCode());
    assertNotEquals(a, Position.ZERO);
    assertNotEquals(a, "x");
    assertEquals("qty=1.0 basis=10.0", a.toString());
  }

  @Test public void txRejectsIllegalValuesAndPrints() {
    String[][] bad = {{"0", "1", "0"}, {"1", "0", "0"}, {"1", "1", "-1"}};
    for (String[] b : bad) {
      try { Tx.of(Tx.Type.BUY, "A", "2024-01-02", b[0], b[1], b[2]); fail(Arrays.toString(b)); }
      catch (IllegalArgumentException expected) { }
    }
    try { new Tx(null, TODAY, Tx.Type.BUY, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ZERO); fail(); }
    catch (NullPointerException expected) { }
    assertEquals("BUY AAA 2024-01-02 q=1 p=10", buy("2024-01-02", "1", "10", "0").toString());
  }

  @Test public void ledgerRejectsFutureRowsAndOverselling() {
    try { Ledger.of(Collections.singletonList(buy("2024-03-02", "1", "1", "0")), TODAY); fail(); }
    catch (IllegalArgumentException e) { assertTrue(e.getMessage().startsWith("future date")); }
    try { Ledger.of(Collections.singletonList(sell("2024-01-02", "1", "1")), TODAY); fail(); }
    catch (IllegalArgumentException e) { assertTrue(e.getMessage().contains("exceed")); }
  }

  @Test public void aBackDatedSellThatWouldStarveALaterSellIsRefused() {
    Ledger l = Ledger.of(Arrays.asList(buy("2024-01-02", "5", "1", "0"), sell("2024-01-10", "5", "1")), TODAY);
    assertFalse(l.canAdd(sell("2024-01-05", "1", "1"))); // holdings would be negative on Jan 10
    assertTrue(l.canAdd(buy("2024-01-05", "1", "1", "0")));
  }

  @Test public void ledgerPositionsAndRows() {
    Tx b1 = buy("2024-01-02", "10", "100", "0");
    Tx s1 = sell("2024-01-05", "4", "100");
    Ledger l = Ledger.of(Arrays.asList(s1, b1), TODAY); // input order irrelevant
    assertEquals(2, l.rows().size());
    assertEquals(Collections.singleton("AAA"), l.tickers());
    assertEquals(0, BigDecimal.TEN.compareTo(l.position("AAA", LocalDate.of(2024, 1, 4)).quantity));
    assertEquals(0, new BigDecimal("6").compareTo(l.position("AAA", LocalDate.of(2024, 1, 5)).quantity));
    assertEquals(Position.ZERO, l.position("AAA", LocalDate.of(2024, 1, 1)));
    assertEquals(Collections.singletonList(s1), l.rowsOn("AAA", LocalDate.of(2024, 1, 5)));
    assertTrue(l.rowsOn("ZZZ", LocalDate.of(2024, 1, 5)).isEmpty());
    Ledger bigger = l.with(buy("2024-01-06", "1", "1", "0"));
    assertEquals(3, bigger.rows().size());
    assertEquals("original is unchanged", 2, l.rows().size());
  }

  @Test(expected = UnsupportedOperationException.class)
  public void ledgerRowsAreReadOnly() {
    Ledger.of(Collections.<Tx>emptyList(), TODAY).rows().add(buy("2024-01-02", "1", "1", "0"));
  }

  @Test public void propertyHarnessFindsNoFailuresOnAShortRun() {
    // FoldTests.main ends with System.exit(failures == 0 ? 0 : 1); trap it to read the exit status.
    SecurityManager old = System.getSecurityManager();
    final int[] status = {-1};
    System.setSecurityManager(new SecurityManager() {
      @Override public void checkPermission(java.security.Permission p) { }
      @Override public void checkExit(int s) { status[0] = s; throw new SecurityException("exit " + s); }
    });
    try {
      FoldTests.main(new String[]{"20240601", "300"});
      fail("expected exit");
    } catch (SecurityException expected) {
      assertEquals(0, status[0]);
    } finally {
      System.setSecurityManager(old);
    }
    assertEquals(0, FoldTests.failures);
  }
}
