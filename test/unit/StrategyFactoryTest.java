package unit;

import static org.junit.Assert.*;

import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

import models.InvalidStrategyInputException;
import models.InvalidStrategyInputException.Field;
import models.Strategy;
import models.StrategyFactory;
import models.StrategyPlan;

public class StrategyFactoryTest {
  private static final String DCA = "Dollar Cost Averaging";
  private static final List<String> W = Arrays.asList("60", "40");

  private static StrategyPlan ok(String type, String end, List<String> w) throws Exception {
    return StrategyFactory.create(type, "plan", "1000", "5", "2021-01-04", end, "7", w);
  }

  private static Field failure(String type, String amount, String comm, String start, String end,
                               String freq, List<String> w) {
    try {
      StrategyFactory.create(type, "n", amount, comm, start, end, freq, w);
    } catch (InvalidStrategyInputException e) {
      return e.field();
    }
    return null;
  }

  @Test public void buildsADollarCostAveragingPlanFromFormText() throws Exception {
    StrategyPlan p = ok(DCA, "2021-03-01", W);
    assertEquals(Strategy.DOLLAR_COST_AVERAGING, p.type());
    assertEquals("plan", p.name());
    assertEquals(1000.0, p.amount(), 0);
    assertEquals(5.0, p.commission(), 0);
    assertEquals(7, p.frequency());
    assertEquals("2021-01-04", new SimpleDateFormat("yyyy-MM-dd").format(p.startDate()));
    assertEquals("2021-03-01", new SimpleDateFormat("yyyy-MM-dd").format(p.endDate()));
    assertEquals(Arrays.asList(60.0, 40.0), p.weights());
  }

  @Test public void typeLookupIsCaseInsensitive() throws Exception {
    assertEquals(Strategy.DOLLAR_COST_AVERAGING, ok("dollar cost averaging", "", W).type());
  }

  @Test public void blankEndDateMeansUpToToday() throws Exception {
    assertEquals(java.time.LocalDate.now().toString(),
            new SimpleDateFormat("yyyy-MM-dd").format(ok(DCA, "", W).endDate()));
  }

  @Test public void aFrequencyBelowOneDayIsRejected() {
    assertEquals(Field.FREQUENCY, failure(DCA, "100", "1", "2021-01-04", "", "0", W));
    assertEquals(Field.FREQUENCY, failure(DCA, "100", "1", "2021-01-04", "", "-7", W));
  }

  @Test public void weightsWithinTwoHundredthsOfOneHundredAreAccepted() throws Exception {
    assertEquals(2, ok(DCA, "", Arrays.asList("50.01", "50")).weights().size());
  }

  @Test(expected = UnsupportedOperationException.class)
  public void theReturnedWeightsCannotBeChanged() throws Exception {
    ok(DCA, "", W).weights().add(1.0);
  }

  @Test public void unknownTypeIsRejected() {
    assertEquals(Field.TYPE, failure("Momentum", "1", "1", "2021-01-04", "", "7", W));
  }

  @Test public void badStartDate() {
    assertEquals(Field.START_DATE, failure(DCA, "1", "1", "2021-02-30", "", "7", W));
  }

  @Test public void badEndDate() {
    assertEquals(Field.END_DATE, failure(DCA, "1", "1", "2021-01-04", "tomorrow", "7", W));
  }

  @Test public void badCommission() {
    assertEquals(Field.COMMISSION, failure(DCA, "1", "x", "2021-01-04", "", "7", W));
  }

  @Test public void badAmount() {
    assertEquals(Field.AMOUNT, failure(DCA, "x", "1", "2021-01-04", "", "7", W));
  }

  @Test public void badFrequency() {
    assertEquals(Field.FREQUENCY, failure(DCA, "1", "1", "2021-01-04", "", "weekly", W));
    assertEquals(Field.FREQUENCY, failure(DCA, "1", "1", "2021-01-04", "", "1.5", W));
  }

  @Test public void nonNumericWeight() {
    assertEquals(Field.WEIGHT, failure(DCA, "1", "1", "2021-01-04", "", "7", Arrays.asList("60", "abc")));
  }

  @Test public void weightsNotSummingToOneHundred() {
    assertEquals(Field.WEIGHT, failure(DCA, "1", "1", "2021-01-04", "", "7", Arrays.asList("60", "39.9")));
  }

  @Test public void checksRunInTheOriginalOrder() {
    // start date is checked before commission, commission before amount, amount before frequency
    assertEquals(Field.START_DATE, failure(DCA, "x", "x", "bad", "bad", "x", W));
    assertEquals(Field.END_DATE, failure(DCA, "x", "x", "2021-01-04", "bad", "x", W));
    assertEquals(Field.COMMISSION, failure(DCA, "x", "x", "2021-01-04", "", "x", W));
    assertEquals(Field.AMOUNT, failure(DCA, "x", "1", "2021-01-04", "", "x", W));
    assertEquals(Field.FREQUENCY, failure(DCA, "1", "1", "2021-01-04", "", "x", Arrays.asList("x")));
  }
}
