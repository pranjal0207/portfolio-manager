package fold;

import java.time.LocalDate;
import java.util.*;

/**
 * An accepted ledger: a set of rows for which holdings are >= 0 at the end of EVERY date, for
 * every ticker, and no row is dated after {@code today}. Date rule: a row dated d is included in
 * the position for d. Construction throws otherwise, so a Ledger value is always valid.
 * Input order is irrelevant (rows are grouped by day).
 */
public final class Ledger {
  private final List<Tx> rows;
  private final LocalDate today;

  private Ledger(List<Tx> rows, LocalDate today) {
    this.rows = rows;
    this.today = today;
    for (Tx t : rows) if (t.date.isAfter(today)) throw new IllegalArgumentException("future date: " + t);
    for (String ticker : tickers()) { // validates every day
      Position p = Position.ZERO;
      for (List<Tx> day : byDay(ticker, null).values()) p = p.after(day);
    }
  }

  public static Ledger of(Collection<Tx> rows, LocalDate today) { return new Ledger(new ArrayList<>(rows), today); }

  public Ledger with(Tx t) { List<Tx> r = new ArrayList<>(rows); r.add(t); return new Ledger(r, today); }

  /** True iff adding t (back-dated or not) leaves a valid ledger. */
  public boolean canAdd(Tx t) {
    try { with(t); return true; } catch (IllegalArgumentException e) { return false; }
  }

  public List<Tx> rows() { return Collections.unmodifiableList(rows); }

  public Set<String> tickers() { Set<String> s = new TreeSet<>(); for (Tx t : rows) s.add(t.ticker); return s; }

  /** Position at the end of {@code date}, rows dated on {@code date} included. */
  public Position position(String ticker, LocalDate date) {
    Position p = Position.ZERO;
    for (List<Tx> day : byDay(ticker, date).values()) p = p.after(day);
    return p;
  }

  public List<Tx> rowsOn(String ticker, LocalDate date) {
    List<Tx> r = new ArrayList<>();
    for (Tx t : rows) if (t.ticker.equals(ticker) && t.date.equals(date)) r.add(t);
    return r;
  }

  private SortedMap<LocalDate, List<Tx>> byDay(String ticker, LocalDate upTo) {
    SortedMap<LocalDate, List<Tx>> m = new TreeMap<>();
    for (Tx t : rows)
      if (t.ticker.equals(ticker) && (upTo == null || !t.date.isAfter(upTo)))
        m.computeIfAbsent(t.date, k -> new ArrayList<>()).add(t);
    return m;
  }
}
