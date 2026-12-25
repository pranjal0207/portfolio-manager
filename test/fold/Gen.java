package fold;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/** Seeded random generators shared by the tests. */
final class Gen {
  static final LocalDate BASE = LocalDate.of(2024, 1, 1);
  static final LocalDate TODAY = LocalDate.of(2024, 3, 1); // a fixed clock keeps runs replayable
  static final String[] TICKERS = {"AAA", "BBB"};

  static LocalDate day(int offset) { return BASE.plusDays(offset); }

  /** Random attempt. Quantities are whole or tenths so that double sums are sometimes inexact. */
  static Tx tx(Random r, int maxDay, boolean allowToday) {
    String tk = TICKERS[r.nextInt(TICKERS.length)];
    LocalDate d = allowToday && r.nextInt(25) == 0 ? TODAY : day(r.nextInt(maxDay));
    boolean tenths = r.nextBoolean();
    BigDecimal q = tenths ? BigDecimal.valueOf(1 + r.nextInt(30), 1) : BigDecimal.valueOf(1 + r.nextInt(8));
    BigDecimal p = BigDecimal.valueOf(100 + r.nextInt(4000), 2);
    BigDecimal c = r.nextInt(3) == 0 ? BigDecimal.valueOf(r.nextInt(500), 2) : BigDecimal.ZERO;
    return new Tx(tk, d, r.nextInt(5) < 3 ? Tx.Type.BUY : Tx.Type.SELL, q, p, c);
  }

  static List<Tx> attempts(Random r, int n, int maxDay, boolean allowToday) {
    List<Tx> l = new ArrayList<>();
    for (int i = 0; i < n; i++) l.add(tx(r, maxDay, allowToday));
    return l;
  }

  /** Feed attempts to the fold's own acceptance rule; keep what it accepts. */
  static Ledger accepted(List<Tx> attempts) {
    Ledger l = Ledger.of(List.of(), TODAY);
    for (Tx t : attempts) if (l.canAdd(t)) l = l.with(t);
    return l;
  }
}
