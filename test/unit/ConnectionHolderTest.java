package unit;

import static org.junit.Assert.*;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.Test;

import utils.ConnectionHolder;

public class ConnectionHolderTest {
  private final ConnectionHolder holder = ConnectionHolder.getInstance();

  @After public void restore() { holder.reset(); }

  @Test public void getInstanceAlwaysReturnsTheSameObject() {
    assertSame(holder, ConnectionHolder.getInstance());
  }

  @Test public void sameCredentialsReuseTheConnection() throws SQLException {
    AtomicInteger opened = new AtomicInteger();
    FakeJdbc fake = new FakeJdbc();
    holder.setFactory((u, p) -> { opened.incrementAndGet(); return fake.connection(); });
    Connection a = holder.get("root", "pw");
    Connection b = holder.get("root", "pw");
    assertSame(a, b);
    assertEquals(1, opened.get());
  }

  @Test public void differentCredentialsOpenANewConnection() throws SQLException {
    AtomicInteger opened = new AtomicInteger();
    holder.setFactory((u, p) -> { opened.incrementAndGet(); return new FakeJdbc().connection(); });
    Connection a = holder.get("root", "pw");
    Connection b = holder.get("root", "other");
    assertNotSame(a, b);
    assertEquals(2, opened.get());
  }

  @Test public void aClosedConnectionIsReplaced() throws SQLException {
    FakeJdbc first = new FakeJdbc();
    FakeJdbc second = new FakeJdbc();
    FakeJdbc[] queue = {first, second};
    int[] i = {0};
    holder.setFactory((u, p) -> queue[i[0]++].connection());
    Connection a = holder.get("u", "p");
    first.markClosed();
    Connection b = holder.get("u", "p");
    assertNotSame(a, b);
    assertFalse(b.isClosed());
  }

  @Test public void setFactoryDropsTheCachedConnection() throws SQLException {
    holder.setFactory((u, p) -> new FakeJdbc().connection());
    Connection a = holder.get("u", "p");
    holder.setFactory((u, p) -> new FakeJdbc().connection());
    assertNotSame(a, holder.get("u", "p"));
  }

  @Test(expected = NullPointerException.class)
  public void aFactoryThatReturnsNullIsRejected() throws SQLException {
    holder.setFactory((u, p) -> null);
    holder.get("u", "p");
  }

  @Test(expected = NullPointerException.class)
  public void nullFactoryIsRejected() { holder.setFactory(null); }

  @Test public void factoryFailureReachesTheCaller() {
    holder.setFactory((u, p) -> { throw new SQLException("no server"); });
    try { holder.get("u", "p"); fail(); } catch (SQLException e) { assertEquals("no server", e.getMessage()); }
  }

  @Test public void resetRestoresTheMySqlFactoryWithTheOriginalUrl() throws Exception {
    // A fake java.sql.Driver registered for the production URL stands in for MySQL.
    String[] seen = new String[3];
    Connection conn = new FakeJdbc().connection();
    java.sql.Driver driver = (java.sql.Driver) java.lang.reflect.Proxy.newProxyInstance(
            getClass().getClassLoader(), new Class<?>[]{java.sql.Driver.class}, (proxy, m, a) -> {
      switch (m.getName()) {
        case "acceptsURL": return ((String) a[0]).startsWith("jdbc:mysql://localhost:3306/");
        case "connect":
          seen[0] = (String) a[0];
          seen[1] = ((java.util.Properties) a[1]).getProperty("user");
          seen[2] = ((java.util.Properties) a[1]).getProperty("password");
          return conn;
        case "toString": return "fake mysql driver";
        case "hashCode": return 1;
        case "equals": return proxy == a[0];
        default: throw new UnsupportedOperationException(m.getName());
      }
    });
    java.sql.DriverManager.registerDriver(driver);
    try {
      holder.setFactory((u, p) -> new FakeJdbc().connection());
      holder.reset();
      assertSame(conn, holder.get("root", "secret"));
      assertEquals("jdbc:mysql://localhost:3306/portfolio_manager", seen[0]);
      assertEquals("root", seen[1]);
      assertEquals("secret", seen[2]);
    } finally {
      java.sql.DriverManager.deregisterDriver(driver);
    }
  }

  @Test public void withNoDriverTheRealFactoryFailsWithASqlException() {
    holder.reset();
    try { holder.get("u", "p"); fail("expected the real MySQL factory"); }
    catch (SQLException expected) { assertNotNull(expected.getMessage()); }
  }

  @Test public void concurrentCallersShareOneConnection() throws Exception {
    AtomicInteger opened = new AtomicInteger();
    holder.setFactory((u, p) -> { opened.incrementAndGet(); return new FakeJdbc().connection(); });
    int n = 16;
    Connection[] got = new Connection[n];
    CountDownLatch go = new CountDownLatch(1);
    Thread[] ts = new Thread[n];
    for (int i = 0; i < n; i++) {
      final int k = i;
      ts[i] = new Thread(() -> {
        try { go.await(); got[k] = holder.get("u", "p"); } catch (Exception e) { throw new RuntimeException(e); }
      });
      ts[i].start();
    }
    go.countDown();
    for (Thread t : ts) t.join();
    assertEquals(1, opened.get());
    for (Connection c : got) assertSame(got[0], c);
  }
}
