package utils;

import java.util.List;

import models.StockDataModel;
import models.StockModel;

/**
 * This class implements the Stock Data API Model.
 * It has methods which call Alpha Vantage API to extract
 * the requested data for particular stock.
 */
public class AlphaVantageModel implements StockDataAPIModel {
  /** Name of the environment variable that holds the Alpha Vantage API key. */
  public static final String API_KEY_ENV = "ALPHA_VANTAGE_API_KEY";
  private final String configuredKey;
  private final HttpRequestModel httpRequestModel;

  /**
   * Public constructor to initialize the alpha vantage model.
   */
  public AlphaVantageModel() {
    this(new HttpRequestModelImpl());
  }

  /** Lets tests supply canned HTTP responses instead of calling the network. */
  public AlphaVantageModel(HttpRequestModel httpRequestModel) {
    this(httpRequestModel, System.getenv(API_KEY_ENV));
  }

  /** The key is passed in, so tests need no environment and no real key. */
  public AlphaVantageModel(HttpRequestModel httpRequestModel, String apiKey) {
    this.httpRequestModel = httpRequestModel;
    this.configuredKey = apiKey;
  }

  /** Read when a request is built, so constructing the model never needs the key. */
  private String apiKey() {
    if (configuredKey == null || configuredKey.isBlank()) {
      throw new IllegalStateException("Set the " + API_KEY_ENV + " environment variable");
    }
    return configuredKey;
  }

  @Override
  public List<StockDataModel> getTimeSeriesDataForAStock(String tickerName)
          throws RuntimeException {
    String result = httpRequestModel.fetchUrl(generateUrlForTimeSeriesData(tickerName));
    return new CustomCSVParserModelImpl().toListOfStockDataModel(result, tickerName);
  }

  @Override
  public List<StockModel> getSupportedStocks() {
    String result = httpRequestModel.fetchUrl(generateUrlForStocksListData());
    return new CustomCSVParserModelImpl().toListOfStocks(result);
  }

  private String generateUrlForTimeSeriesData(String tickerName) {
    return "https://www.alphavantage"
            + ".co/query?function=TIME_SERIES_DAILY"
            + "&outputsize=full"
            + "&symbol"
            + "="
            + tickerName
            + "&apikey="
            + apiKey()
            + "&datatype=csv";
  }

  private String generateUrlForStocksListData() {
    return "https://www.alphavantage"
            + ".co/query?function=LISTING_STATUS"
            + "&apikey="
            + apiKey();
  }
}