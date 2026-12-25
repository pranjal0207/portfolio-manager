package fold;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * TRANSLITERATION FROM READING, NOT THE REAL DATABASE. MySQL was not run. This class copies the
 * rules of the stored SQL as I read them (doubles, row order, comparison operators), so every
 * disagreement with the fold means "as the code reads", not "observed in MySQL".
 * Line numbers refer to files under db/.
 */
final class AsBuiltModel {
  static final class Row {
    final String ticker; final LocalDate date; final boolean sell; final double qty, price, comm;
    Row(Tx t) {
      ticker = t.ticker; date = t.date; sell = t.type == Tx.Type.SELL;
      qty = t.quantity.doubleValue(); price = t.price.doubleValue(); comm = t.commission.doubleValue();
    }
  }

  // transaction.quantity/price/commission are DOUBLE (project_dbms_ddl.sql:46-48,50), rows kept in insertion order.
  final List<Row> rows = new ArrayList<>();

  /** table_functions.sql:6-47 quantity_stock_till_date: DOUBLE running sum of rows with date <= date_in (line 22). */
  double quantityTillDate(LocalDate d, String ticker) {
    double q = 0;
    for (Row r : rows) if (r.ticker.equals(ticker) && !r.date.isAfter(d)) q = r.sell ? q - r.qty : q + r.qty; // :35-41
    return q;
  }

  /**
   * table_insertions_stored_procedures.sql:108-149 insert_new_transaction. Returns whether the row is accepted.
   * :137 rejects when SYSDATE() <= transaction_date, so a row dated today is rejected (assumes the DATE variable
   * receives the date part of SYSDATE(), the usual MySQL conversion; this is the part I could not run).
   * :141-145 rejects a SELL when quantityin > quantity held up to ITS OWN date; later rows are never looked at.
   */
  boolean wouldAccept(Tx t, LocalDate today) {
    if (!today.isAfter(t.date)) return false;
    double held = quantityTillDate(t.date, t.ticker);
    return !(t.type == Tx.Type.SELL && t.quantity.doubleValue() > held);
  }

  boolean insert(Tx t, LocalDate today) {
    if (!wouldAccept(t, today)) return false;
    rows.add(new Row(t));
    return true;
  }

  /**
   * table_functions.sql:123-171 stock_avg_till_date. total += price*qty for BUY, total -= price*qty for SELL (:156-164),
   * commission ignored, then total / net quantity (:168). Returns null when net quantity is 0: in MySQL a DOUBLE
   * division by zero gives NULL under default settings (MySQL semantics I could not run).
   */
  Double avgTillDate(String ticker, LocalDate d) {
    double total = 0, q = 0;
    for (Row r : rows) {
      if (!r.ticker.equals(ticker) || r.date.isAfter(d)) continue;
      total += r.sell ? -r.price * r.qty : r.price * r.qty;
      q += r.sell ? -r.qty : r.qty;
    }
    return q == 0 ? null : total / q;
  }
}
