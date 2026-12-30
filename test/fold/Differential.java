package fold;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/**
 * Fold (tested oracle) versus AsBuiltModel (transliteration of the original SQL; no database involved).
 * Usage: java fold.Differential [seed] [cases]   Case i uses Random(seed + i); to replay one: java fold.Differential <caseSeed> 1
 */
public final class Differential {
  static final String LATER = "SELL_CHECK_IGNORES_LATER_ROWS", TODAY = "TODAY_REJECTED", FLOAT_REJ = "FLOAT_SUM_REJECTS_EXACT_FIT",
      FLOAT_ACC = "FLOAT_SLOP_ACCEPTS_OVERSELL", AVG = "AVG_WRONG_AFTER_PARTIAL_SELL", AVG0 = "AVG_NULL_WHEN_FLAT";
  static final String[] CATS = {LATER, TODAY, FLOAT_REJ, FLOAT_ACC, AVG, AVG0};

  /** Run attempts through both models; return a detail string if category cat is the first thing that differs, else null. */
  static String find(List<Tx> attempts, String cat) {
    Ledger fold = Ledger.of(List.of(), Gen.TODAY);
    AsBuiltModel asb = new AsBuiltModel();
    for (Tx t : attempts) {
      boolean f = fold.canAdd(t), b = asb.wouldAccept(t, Gen.TODAY);
      if (f != b) {
        String c;
        if (b) {
          boolean exactOwnDateOk = fold.position(t.ticker, t.date).quantity.compareTo(t.quantity) >= 0;
          c = exactOwnDateOk ? LATER : FLOAT_ACC;
        } else c = t.date.equals(Gen.TODAY) ? TODAY : FLOAT_REJ;
        return c.equals(cat) ? t + "  fold=" + (f ? "accept" : "reject") + "  as-built=" + (b ? "accept" : "reject") : null;
      }
      if (f) { fold = fold.with(t); asb.insert(t, Gen.TODAY); }
    }
    for (String tk : fold.tickers()) for (int d = 0; d < 70; d++) {
      LocalDate day = Gen.day(d);
      Position p = fold.position(tk, day);
      Double ab = asb.avgTillDate(tk, day);
      if (p.quantity.signum() > 0 && ab != null && Math.abs(ab - p.averagePrice().doubleValue()) > 1e-4 && cat.equals(AVG)) {
        // avg only compares cleanly without commission: the as-built average ignores it
        if (fold.rows().stream().anyMatch(t -> t.commission.signum() != 0)) continue;
        return tk + " " + day + "  fold avg=" + p.averagePrice().toPlainString() + "  as-built avg=" + ab;
      }
      if (p.quantity.signum() == 0 && !fold.rowsOn(tk, day).isEmpty() && ab == null && cat.equals(AVG0) && fold.position(tk, day).quantity.signum() == 0)
        return tk + " " + day + "  fold avg=0 (qty 0)  as-built avg=NULL (net qty 0, divide by zero)";
    }
    return null;
  }

  static List<Tx> shrink(List<Tx> in, String cat) {
    List<Tx> cur = new ArrayList<>(in);
    for (boolean changed = true; changed; ) {
      changed = false;
      for (int i = 0; i < cur.size(); i++) {
        List<Tx> t = new ArrayList<>(cur); t.remove(i);
        if (find(t, cat) != null) { cur = t; changed = true; i--; }
      }
    }
    return cur;
  }

  static List<Tx> run(long cs) { return Gen.attempts(new Random(cs), 14, 20, true); }

  public static void main(String[] a) {
    long seed = a.length > 0 ? Long.parseLong(a[0]) : 20240601L;
    int cases = a.length > 1 ? Integer.parseInt(a[1]) : 3000;
    System.out.println("seed=" + seed + " cases=" + cases + " (case i uses Random(seed+i); today=" + Gen.TODAY + ")");
    for (String cat : CATS) {
      int hits = 0; long firstSeed = -1;
      for (int i = 0; i < cases; i++) if (find(run(seed + i), cat) != null) { if (hits++ == 0) firstSeed = seed + i; }
      System.out.printf("%n%s: %d of %d generated runs%n", cat, hits, cases);
      if (hits == 0) { System.out.println("  no disagreement found"); continue; }
      List<Tx> min = shrink(run(firstSeed), cat);
      System.out.println("  first failing caseSeed=" + firstSeed + "  (replay: java -cp out fold.Differential " + firstSeed + " 1)");
      System.out.println("  minimal example, inserts in this order:");
      for (Tx t : min) System.out.println("    " + t);
      System.out.println("  -> " + find(min, cat));
    }
    System.out.println();
    System.out.println("hand-picked:");
    hand("0.7+0.1 then sell 0.8", FLOAT_REJ, "BUY AAA 2024-01-01 0.7 10", "BUY AAA 2024-01-02 0.1 10", "SELL AAA 2024-01-03 0.8 10");
    hand("buy 10@100, sell 5@200", AVG, "BUY AAA 2024-01-01 10 100", "SELL AAA 2024-01-02 5 200");
    hand("buy 10, sell 10 later, back-dated sell 5", LATER, "BUY AAA 2024-01-01 10 10", "SELL AAA 2024-01-03 10 10", "SELL AAA 2024-01-02 5 10");
    hand("buy dated today", TODAY, "BUY AAA 2024-03-01 1 10");
    hand("buy 1 sell 1", AVG0, "BUY AAA 2024-01-01 1 10", "SELL AAA 2024-01-02 1 10");
  }

  static void hand(String name, String cat, String... rows) {
    List<Tx> l = new ArrayList<>();
    for (String r : rows) { String[] p = r.split(" "); l.add(Tx.of(Tx.Type.valueOf(p[0]), p[1], p[2], p[3], p[4], "0")); }
    System.out.println("  " + name + " [" + cat + "]: " + find(l, cat));
  }
}
