package unit;

import static org.junit.Assert.*;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.List;

import org.junit.Test;

import models.StockDataModel;
import models.StockModel;
import utils.AlphaVantageModel;
import utils.CustomCSVParserModelImpl;
import utils.HttpRequestModel;
import utils.HttpRequestModelImpl;

public class CsvAndHttpTest {
  private final CustomCSVParserModelImpl parser = new CustomCSVParserModelImpl();
  private static final String PRICES = "timestamp,open,high,low,close,volume\r\n"
          + "2021-03-05,10.5,12,9.5,11.25,1000\r\n"
          + "2021-03-04,10,11,9,10.5,2000";
  private static final String LISTING = "symbol,name,exchange,assetType,ipoDate,delistingDate,status\r\n"
          + "AAPL,Apple Inc,NASDAQ,Stock,1980-12-12,null,Active\r\n"
          + "SPY,An ETF,NYSE ARCA,ETF,1993-01-29,null,Active\r\n"
          + "IBM,IBM,NYSE,Stock,1962-01-02,null,Active";

  @Test public void priceRowsBecomeModelsWithCsvColumnOrderOpenHighLowClose() {
    List<StockDataModel> d = parser.toListOfStockDataModel(PRICES, "AAPL");
    assertEquals(2, d.size());
    StockDataModel m = d.get(0);
    assertEquals("AAPL", m.getTickerName());
    assertEquals("2021-03-05", new SimpleDateFormat("yyyy-MM-dd").format(m.getDate()));
    assertEquals(10.5, m.getOpenPrice(), 0);
    assertEquals(12.0, m.getHighPrice(), 0);
    assertEquals(9.5, m.getLowPrice(), 0);
    assertEquals(11.25, m.getClosePrice(), 0);
    assertEquals(1000, m.getQuantity());
    assertEquals(2000, d.get(1).getQuantity());
  }

  @Test public void volumesBeyondTheIntRangeAreRead() {
    assertEquals(3_000_000_000L,
            parser.toListOfStockDataModel("h\r\n2021-03-05,1,2,3,4,3000000000", "X").get(0).getQuantity());
  }

  @Test public void headerOnlyGivesAnEmptyList() {
    assertTrue(parser.toListOfStockDataModel("timestamp,open,high,low,close,volume", "X").isEmpty());
  }

  @Test public void aBadPriceDateIsWrappedInRuntimeException() {
    try { parser.toListOfStockDataModel("h\r\nnot-a-date,1,2,3,4,5", "X"); fail(); }
    catch (RuntimeException e) { assertTrue(e.getCause() instanceof java.text.ParseException); }
  }

  @Test(expected = NumberFormatException.class)
  public void aBadPriceNumberThrowsAndModelTurnsItIntoASqlException() {
    parser.toListOfStockDataModel("h\r\n2021-03-05,x,2,3,4,5", "X");
  }

  @Test public void onlyAssetTypeStockIsKeptFromTheListing() {
    List<StockModel> s = parser.toListOfStocks(LISTING);
    assertEquals(2, s.size());
    assertEquals("AAPL", s.get(0).getStockTicker());
    assertEquals("Apple Inc", s.get(0).getStockName());
    assertEquals("NASDAQ", s.get(0).getExchangeName());
    assertEquals("Stock", s.get(0).getAssetType());
    assertEquals("Active", s.get(0).getStatus());
    assertNull(s.get(0).getDelistingDate());
    assertEquals("IBM", s.get(1).getStockTicker());
  }

  @Test public void aBadListingDateIsWrapped() {
    try { parser.toListOfStocks("h\r\nA,B,C,Stock,bad"); fail(); }
    catch (RuntimeException e) { assertTrue(e.getCause() instanceof java.text.ParseException); }
  }

  @Test public void fetchUrlReadsTheWholeBody() throws Exception {
    File f = File.createTempFile("http", ".txt");
    f.deleteOnExit();
    Files.write(f.toPath(), "hello\r\nworld".getBytes(StandardCharsets.UTF_8));
    assertEquals("hello\r\nworld", new HttpRequestModelImpl().fetchUrl(f.toURI().toString()));
  }

  @Test public void fetchUrlRejectsAMalformedUrl() {
    try { new HttpRequestModelImpl().fetchUrl("not a url"); fail(); }
    catch (RuntimeException e) { assertEquals("Failed to fetch data from URL", e.getMessage()); }
  }

  @Test public void fetchUrlReportsAnUnreadableUrl() {
    try { new HttpRequestModelImpl().fetchUrl("file:///definitely/not/here.csv"); fail(); }
    catch (IllegalArgumentException e) { assertEquals("Failed to get meaningful data from URL", e.getMessage()); }
  }

  @Test public void alphaVantageBuildsTheExpectedUrlsAndParsesTheReply() {
    String[] seen = new String[2];
    HttpRequestModel http = url -> {
      if (url.contains("TIME_SERIES_DAILY")) { seen[0] = url; return PRICES; }
      seen[1] = url; return LISTING;
    };
    AlphaVantageModel api = new AlphaVantageModel(http, "test-key");
    assertEquals(2, api.getTimeSeriesDataForAStock("AAPL").size());
    assertEquals(2, api.getSupportedStocks().size());
    assertTrue(seen[0].startsWith("https://www.alphavantage.co/query?function=TIME_SERIES_DAILY&outputsize=full&symbol=AAPL&apikey="));
    assertTrue(seen[0].contains("&apikey=test-key"));
    assertTrue(seen[0].endsWith("&datatype=csv"));
    assertTrue(seen[1].startsWith("https://www.alphavantage.co/query?function=LISTING_STATUS&apikey="));
  }

  @Test public void aMissingKeyFailsWithAClearMessageAndNeverCallsTheNetwork() {
    int[] calls = {0};
    HttpRequestModel http = url -> { calls[0]++; return PRICES; };
    for (String missing : new String[] {null, "", "  "}) {
      AlphaVantageModel api = new AlphaVantageModel(http, missing);
      try {
        api.getSupportedStocks();
        fail("expected IllegalStateException for key '" + missing + "'");
      } catch (IllegalStateException e) {
        assertTrue(e.getMessage().contains(AlphaVantageModel.API_KEY_ENV));
      }
    }
    assertEquals(0, calls[0]);
  }

  @Test public void defaultConstructorStillBuilds() {
    assertNotNull(new AlphaVantageModel()); // does not touch the network until a method is called
  }
}
