package fold;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/**
 * Property tests of the fold. Usage: java fold.FoldTests [seed] [cases]
 * Case i uses Random(seed + i). A failure prints that case seed; replay with: java fold.FoldTests <caseSeed> 1
 */
public final class FoldTests {
  static final int DAYS = 40;
  static int failures = 0;

  static void fail(String prop, long caseSeed, String msg) {
    failures++;
    System.out.println("FAIL " + prop + " caseSeed=" + caseSeed + " (replay: java fold.FoldTests " + caseSeed + " 1) " + msg);
  }

  /** Brute-force holdings from raw rows, independent of Position/Ledger. */
  static BigDecimal rawQty(Collection<Tx> rows, String tk, LocalDate d) {
    BigDecimal q = BigDecimal.ZERO;
    for (Tx t : rows)
      if (t.ticker.equals(tk) && !t.date.isAfter(d)) q = t.type == Tx.Type.BUY ? q.add(t.quantity) : q.subtract(t.quantity);
    return q;
  }

  public static void main(String[] a) {
    long seed = a.length > 0 ? Long.parseLong(a[0]) : 20240601L;
    int cases = a.length > 1 ? Integer.parseInt(a[1]) : 3000;
    int checkedA = 0, checkedB = 0, checkedC = 0, dAccept = 0, dReject = 0, dRejectLaterOnly = 0, dBackDated = 0;
    for (int i = 0; i < cases; i++) {
      long cs = seed + i;
      Random r = new Random(cs);
      List<Tx> attempts = Gen.attempts(r, 60, DAYS, false);
      Ledger l = Gen.accepted(attempts);

      // (a) never negative, and quantity agrees with a brute-force sum
      for (String tk : l.tickers()) for (int d = 0; d <= DAYS; d++) {
        LocalDate day = Gen.day(d);
        BigDecimal q = l.position(tk, day).quantity;
        checkedA++;
        if (q.signum() < 0 || q.compareTo(rawQty(l.rows(), tk, day)) != 0) fail("a-nonnegative", cs, tk + " " + day + " qty=" + q);
      }

      // (b) order independence: a shuffled copy gives identical positions on every date
      List<Tx> shuffled = new ArrayList<>(l.rows());
      Collections.shuffle(shuffled, new Random(cs ^ 0x5DEECE66DL));
      Ledger s;
      try { s = Ledger.of(shuffled, Gen.TODAY); } catch (IllegalArgumentException e) { fail("b-order", cs, "shuffled ledger rejected: " + e.getMessage()); continue; }
      for (String tk : l.tickers()) for (int d = 0; d <= DAYS; d++) {
        checkedB++;
        if (!l.position(tk, Gen.day(d)).equals(s.position(tk, Gen.day(d)))) fail("b-order", cs, tk + " day " + d);
      }

      // (c) incremental: position(d) = position(d-1).after(rows of d) = fold of the prefix ledger of rows <= d
      for (String tk : l.tickers()) for (int d = 1; d <= DAYS; d++) {
        LocalDate day = Gen.day(d);
        Position inc = l.position(tk, day.minusDays(1)).after(l.rowsOn(tk, day));
        List<Tx> prefix = new ArrayList<>();
        for (Tx t : l.rows()) if (!t.date.isAfter(day)) prefix.add(t);
        Position fromPrefix = Ledger.of(prefix, Gen.TODAY).position(tk, day);
        checkedC++;
        if (!inc.equals(l.position(tk, day)) || !fromPrefix.equals(inc)) fail("c-incremental", cs, tk + " " + day);
      }

      // (d) a new sell is accepted iff holdings minus the sell stay >= 0 on every date from its date on
      Tx sell = new Tx(Gen.TICKERS[r.nextInt(2)], Gen.day(r.nextInt(DAYS)), Tx.Type.SELL,
          BigDecimal.valueOf(1 + r.nextInt(40), 1), BigDecimal.TEN, BigDecimal.ZERO);
      boolean oracle = true, ownDateOk = rawQty(l.rows(), sell.ticker, sell.date).compareTo(sell.quantity) >= 0;
      for (int d = 0; d <= DAYS + 1; d++) {
        LocalDate day = Gen.day(d);
        if (!day.isBefore(sell.date) && rawQty(l.rows(), sell.ticker, day).subtract(sell.quantity).signum() < 0) oracle = false;
      }
      boolean got = l.canAdd(sell);
      if (got != oracle) fail("d-backdated-sell", cs, sell + " fold=" + got + " oracle=" + oracle);
      if (got) dAccept++; else dReject++;
      if (!got && ownDateOk) dRejectLaterOnly++; // rejected only because of a later date
      if (got && l.rows().stream().anyMatch(t -> t.ticker.equals(sell.ticker) && t.date.isAfter(sell.date))) dBackDated++;
    }

    // (e) the float case, exactly
    Ledger f = Ledger.of(List.of(
        Tx.of(Tx.Type.BUY, "AAA", "2024-01-01", "0.7", "10", "0"),
        Tx.of(Tx.Type.BUY, "AAA", "2024-01-02", "0.1", "10", "0")), Gen.TODAY);
    Tx s08 = Tx.of(Tx.Type.SELL, "AAA", "2024-01-03", "0.8", "10", "0");
    if (!f.canAdd(s08) || f.with(s08).position("AAA", Gen.day(3)).quantity.signum() != 0) fail("e-float", 0, "0.7+0.1-0.8 not exactly accepted");
    System.out.println("(e) double: 0.7 + 0.1 = " + (0.7 + 0.1) + ", 0.8 > that is " + (0.8 > 0.7 + 0.1) + "; exact decimals: sell 0.8 accepted");

    // illegal states are unrepresentable / rejected
    expectThrow("negative quantity", () -> Tx.of(Tx.Type.BUY, "AAA", "2024-01-01", "-1", "10", "0"));
    expectThrow("oversell", () -> Ledger.of(List.of(Tx.of(Tx.Type.SELL, "AAA", "2024-01-01", "1", "10", "0")), Gen.TODAY));
    expectThrow("future date", () -> Ledger.of(List.of(Tx.of(Tx.Type.BUY, "AAA", "2024-03-02", "1", "10", "0")), Gen.TODAY));
    expectThrow("back-dated sell breaking a later sell", () -> Ledger.of(List.of(
        Tx.of(Tx.Type.BUY, "AAA", "2024-01-01", "10", "10", "0"),
        Tx.of(Tx.Type.SELL, "AAA", "2024-01-03", "10", "10", "0"),
        Tx.of(Tx.Type.SELL, "AAA", "2024-01-02", "5", "10", "0")), Gen.TODAY));

    System.out.println("seed=" + seed + " cases=" + cases);
    System.out.println("(a) non-negative: " + checkedA + " ticker-date checks");
    System.out.println("(b) order independence: " + checkedB + " ticker-date checks");
    System.out.println("(c) incremental: " + checkedC + " ticker-date checks");
    System.out.println("(d) back-dated sell: " + (dAccept + dReject) + " cases, accepted=" + dAccept + " (of which before a later row=" + dBackDated
        + "), rejected=" + dReject + " (of which rejected only because of a LATER date=" + dRejectLaterOnly + ")");
    System.out.println(failures == 0 ? "ALL PROPERTIES PASSED" : failures + " FAILURES");
    System.exit(failures == 0 ? 0 : 1);
  }

  static void expectThrow(String what, Runnable r) {
    try { r.run(); } catch (IllegalArgumentException e) { System.out.println("rejected as expected: " + what); return; }
    fail("illegal-state", 0, what + " was accepted");
  }
}
