package fold;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/** One ledger row. Illegal values cannot be constructed. */
public final class Tx {
  public enum Type { BUY, SELL }

  public final String ticker;
  public final LocalDate date;
  public final Type type;
  public final BigDecimal quantity;
  public final BigDecimal price;
  public final BigDecimal commission;

  public Tx(String ticker, LocalDate date, Type type, BigDecimal quantity, BigDecimal price, BigDecimal commission) {
    this.ticker = Objects.requireNonNull(ticker);
    this.date = Objects.requireNonNull(date);
    this.type = Objects.requireNonNull(type);
    if (quantity.signum() <= 0) throw new IllegalArgumentException("quantity must be > 0: " + quantity);
    if (price.signum() <= 0) throw new IllegalArgumentException("price must be > 0: " + price);
    if (commission.signum() < 0) throw new IllegalArgumentException("commission must be >= 0: " + commission);
    this.quantity = quantity;
    this.price = price;
    this.commission = commission;
  }

  public static Tx of(Type t, String ticker, String date, String qty, String price, String comm) {
    return new Tx(ticker, LocalDate.parse(date), t, new BigDecimal(qty), new BigDecimal(price), new BigDecimal(comm));
  }

  @Override public String toString() {
    return type + " " + ticker + " " + date + " q=" + quantity.toPlainString() + " p=" + price.toPlainString();
  }
}
