package models;

import java.util.Date;
import java.util.List;

/** A validated request to run an investment strategy. Built only by {@link StrategyFactory}. */
public interface StrategyPlan {
  Strategy type();

  String name();

  Date startDate();

  /** Today when the user left the end date blank. */
  Date endDate();

  double amount();

  double commission();

  int frequency();

  /** One weight per stock, in input order; sums to 100 within 0.02. */
  List<Double> weights();
}
