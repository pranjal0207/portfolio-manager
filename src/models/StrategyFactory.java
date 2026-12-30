package models;

import java.text.DateFormat;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

/**
 * Factory for {@link StrategyPlan}: turns the raw strings from the form into a validated plan and
 * picks the concrete class from the strategy type. Today the only type is dollar-cost averaging;
 * a second type is one more case in {@link #create}.
 */
public final class StrategyFactory {
  private StrategyFactory() { }

  /** Validation order matches the original controller: dates, commission, amount, frequency, weights. */
  public static StrategyPlan create(String typeText, String name, String amountText, String commissionText,
                                    String startText, String endText, String frequencyText,
                                    List<String> weightTexts) throws InvalidStrategyInputException {
    Strategy type = Strategy.fromString(typeText);
    if (type == null) {
      throw new InvalidStrategyInputException(InvalidStrategyInputException.Field.TYPE,
              "unknown strategy type: " + typeText);
    }
    DateFormat format = new SimpleDateFormat("yyyy-MM-dd");
    format.setLenient(false);
    Date start = parseDate(format, startText, InvalidStrategyInputException.Field.START_DATE);
    // a blank end date means "up to today": the schedule runs once, when it is saved
    Date end = parseDate(format, endText.equals("") ? LocalDate.now().toString() : endText,
            InvalidStrategyInputException.Field.END_DATE);
    double commission = parseDouble(commissionText, InvalidStrategyInputException.Field.COMMISSION);
    double amount = parseDouble(amountText, InvalidStrategyInputException.Field.AMOUNT);
    int frequency;
    try {
      frequency = Integer.parseInt(frequencyText);
    } catch (NumberFormatException e) {
      throw new InvalidStrategyInputException(InvalidStrategyInputException.Field.FREQUENCY, frequencyText);
    }
    if (frequency <= 0) {
      throw new InvalidStrategyInputException(InvalidStrategyInputException.Field.FREQUENCY, frequencyText);
    }
    List<Double> weights = new ArrayList<>();
    double total = 0;
    for (String w : weightTexts) {
      double d = parseDouble(w, InvalidStrategyInputException.Field.WEIGHT);
      weights.add(d);
      total += d;
    }
    if (Math.abs(total - 100) > 0.02) {
      throw new InvalidStrategyInputException(InvalidStrategyInputException.Field.WEIGHT,
              "weights sum to " + total);
    }
    switch (type) {
      case DOLLAR_COST_AVERAGING:
      default:
        return new DollarCostAveragingPlan(name, start, end, amount, commission, frequency, weights);
    }
  }

  private static Date parseDate(DateFormat format, String text, InvalidStrategyInputException.Field f)
          throws InvalidStrategyInputException {
    try {
      return format.parse(text);
    } catch (ParseException e) {
      throw new InvalidStrategyInputException(f, text);
    }
  }

  private static double parseDouble(String text, InvalidStrategyInputException.Field f)
          throws InvalidStrategyInputException {
    try {
      return Double.parseDouble(text);
    } catch (NumberFormatException e) {
      throw new InvalidStrategyInputException(f, text);
    }
  }

  /** Invest a fixed amount, split by weight, every {@code frequency} days between start and end. */
  static final class DollarCostAveragingPlan implements StrategyPlan {
    private final String name;
    private final Date start;
    private final Date end;
    private final double amount;
    private final double commission;
    private final int frequency;
    private final List<Double> weights;

    DollarCostAveragingPlan(String name, Date start, Date end, double amount, double commission,
                            int frequency, List<Double> weights) {
      this.name = name;
      this.start = start;
      this.end = end;
      this.amount = amount;
      this.commission = commission;
      this.frequency = frequency;
      this.weights = Collections.unmodifiableList(weights);
    }

    @Override public Strategy type() { return Strategy.DOLLAR_COST_AVERAGING; }
    @Override public String name() { return name; }
    @Override public Date startDate() { return start; }
    @Override public Date endDate() { return end; }
    @Override public double amount() { return amount; }
    @Override public double commission() { return commission; }
    @Override public int frequency() { return frequency; }
    @Override public List<Double> weights() { return weights; }
  }
}
