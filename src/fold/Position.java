package fold;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Holding of one ticker at the end of a day. Average-cost rule (moving average):
 * a BUY adds price*qty + commission to the cost basis; a SELL removes the same
 * fraction of the basis as the fraction of shares sold, so the average cost of
 * the remaining shares does not change. Sell commission is not part of the basis.
 * The basis is rounded to SCALE places (HALF_EVEN) once per day with a sell, never otherwise.
 */
public final class Position {
  public static final int SCALE = 6;
  public static final RoundingMode ROUNDING = RoundingMode.HALF_EVEN;
  public static final Position ZERO = new Position(BigDecimal.ZERO, BigDecimal.ZERO);

  public final BigDecimal quantity;
  public final BigDecimal costBasis;

  private Position(BigDecimal quantity, BigDecimal costBasis) {
    this.quantity = quantity;
    this.costBasis = costBasis;
  }

  public BigDecimal averagePrice() {
    return quantity.signum() == 0 ? BigDecimal.ZERO : costBasis.divide(quantity, SCALE, ROUNDING);
  }

  /**
   * The one step of the fold: apply all of one day's rows. Buys are applied before sells and a
   * day's sells are applied as one total, so the result does not depend on the order of the rows.
   * Throws if the day's sells exceed what is held at the end of the buys.
   */
  public Position after(List<Tx> dayRows) {
    BigDecimal q = quantity, cost = costBasis, sold = BigDecimal.ZERO;
    for (Tx t : dayRows) {
      if (t.type == Tx.Type.BUY) {
        q = q.add(t.quantity);
        cost = cost.add(t.price.multiply(t.quantity)).add(t.commission);
      } else {
        sold = sold.add(t.quantity);
      }
    }
    if (sold.signum() == 0) return new Position(q, cost);
    if (sold.compareTo(q) > 0) throw new IllegalArgumentException("sells of " + sold + " exceed holdings " + q);
    BigDecimal left = q.subtract(sold);
    cost = left.signum() == 0 ? BigDecimal.ZERO : cost.multiply(left).divide(q, SCALE, ROUNDING);
    return new Position(left, cost);
  }

  @Override public boolean equals(Object o) {
    return o instanceof Position && quantity.compareTo(((Position) o).quantity) == 0
        && costBasis.compareTo(((Position) o).costBasis) == 0;
  }
  @Override public int hashCode() { return quantity.stripTrailingZeros().hashCode() * 31 + costBasis.stripTrailingZeros().hashCode(); }
  @Override public String toString() { return "qty=" + quantity.toPlainString() + " basis=" + costBasis.toPlainString(); }
}
