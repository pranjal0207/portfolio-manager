package utils;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Objects;

/**
 * Process-wide holder of the one JDBC connection. A Singleton so every DBHandler shares the
 * connection that was opened for the logged-in database user; the factory that opens it is
 * replaceable so tests can hand back a fake Connection instead of calling MySQL.
 */
public final class ConnectionHolder {
  /** Opens a connection for a database user. */
  public interface ConnectionFactory {
    Connection open(String userName, String password) throws SQLException;
  }

  /** The production factory: the same URL DBHandler always used. */
  static final ConnectionFactory MYSQL = (user, pass) ->
          DriverManager.getConnection("jdbc:mysql://localhost:3306/portfolio_manager", user, pass);

  private static final class Lazy { // initialization-on-demand: thread-safe, no lock on read
    static final ConnectionHolder INSTANCE = new ConnectionHolder();
  }

  private ConnectionFactory factory = MYSQL;
  private Connection connection;
  private String openedFor;

  private ConnectionHolder() { }

  public static ConnectionHolder getInstance() {
    return Lazy.INSTANCE;
  }

  /** The cached connection if it is still open for this user, otherwise a new one. */
  public synchronized Connection get(String userName, String password) throws SQLException {
    String key = userName + '\0' + password;
    if (connection == null || !key.equals(openedFor) || connection.isClosed()) {
      connection = Objects.requireNonNull(factory.open(userName, password), "factory returned null");
      openedFor = key;
    }
    return connection;
  }

  /** Replace the factory (tests) and drop any cached connection. */
  public synchronized void setFactory(ConnectionFactory newFactory) {
    this.factory = Objects.requireNonNull(newFactory);
    this.connection = null;
    this.openedFor = null;
  }

  /** Back to the MySQL factory with nothing cached. */
  public synchronized void reset() {
    setFactory(MYSQL);
  }
}
