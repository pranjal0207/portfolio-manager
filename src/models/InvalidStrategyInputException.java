package models;

/** User input for a strategy was rejected; {@link #field()} says which input. */
public class InvalidStrategyInputException extends Exception {
  /** The input that failed, in the order the factory checks them. */
  public enum Field { START_DATE, END_DATE, COMMISSION, AMOUNT, FREQUENCY, WEIGHT, TYPE }

  private final Field field;

  public InvalidStrategyInputException(Field field, String message) {
    super(message);
    this.field = field;
  }

  public Field field() {
    return field;
  }
}
