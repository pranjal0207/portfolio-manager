package unit;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * A scripted stand-in for a JDBC Connection built with java.lang.reflect.Proxy. A stored-procedure
 * call "{ call name(?,?) }" returns whatever rows were registered for "name" (none by default),
 * and every call is recorded as "name(arg1, arg2)" so tests can assert what DBHandler sent.
 * It is a model of the driver, not of MySQL: it runs no SQL.
 */
final class FakeJdbc {
  /** Parameters of one call, 1-based like JDBC. */
  static final class Params {
    final Map<Integer, Object> byIndex = new LinkedHashMap<>();
    Object get(int i) { return byIndex.get(i); }
  }

  final List<String> calls = new ArrayList<>();
  int closedResultSets = 0;
  int connectionsClosed = 0;
  private boolean closed = false;
  private final Map<String, Function<Params, List<Map<String, Object>>>> procs = new HashMap<>();
  private final Map<String, SQLException> failures = new HashMap<>();
  private final Map<String, Integer> failAfter = new HashMap<>();
  private final Map<String, Integer> seen = new HashMap<>();

  static Map<String, Object> row(Object... keyValues) {
    Map<String, Object> m = new LinkedHashMap<>();
    for (int i = 0; i < keyValues.length; i += 2) m.put((String) keyValues[i], keyValues[i + 1]);
    return m;
  }

  private static final String PW_HASH = utils.PasswordHasher.hash("pw");

  /** A login_user row for a user whose password is "pw". */
  static Map<String, Object> account(int id) {
    return row("id", id, "password", PW_HASH);
  }

  @SafeVarargs
  final FakeJdbc on(String proc, Map<String, Object>... rows) {
    List<Map<String, Object>> fixed = java.util.Arrays.asList(rows);
    procs.put(proc, p -> fixed);
    failures.remove(proc);
    return this;
  }

  FakeJdbc on(String proc, Function<Params, List<Map<String, Object>>> byParams) {
    procs.put(proc, byParams);
    failures.remove(proc);
    return this;
  }

  FakeJdbc failOn(String proc, String message) {
    failures.put(proc, new SQLException(message));
    return this;
  }

  /** Let the first {@code okCalls} calls of {@code proc} succeed, then fail every later one. */
  FakeJdbc failAfter(String proc, int okCalls, String message) {
    failures.put(proc, new SQLException(message));
    failAfter.put(proc, okCalls);
    return this;
  }

  List<String> callsTo(String proc) {
    List<String> r = new ArrayList<>();
    for (String c : calls) if (c.startsWith(proc + "(")) r.add(c);
    return r;
  }

  void markClosed() { closed = true; }

  Connection connection() {
    InvocationHandler h = (proxy, m, a) -> {
      switch (m.getName()) {
        case "prepareCall": return statement((String) a[0]);
        case "isClosed": return closed;
        case "close": closed = true; connectionsClosed++; return null;
        default: throw new UnsupportedOperationException("Connection." + m.getName());
      }
    };
    return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Connection.class}, h);
  }

  private CallableStatement statement(String sql) {
    String proc = sql.substring(sql.indexOf("call ") + 5, sql.indexOf('(')).trim();
    Params params = new Params();
    InvocationHandler h = (proxy, m, a) -> {
      String n = m.getName();
      if (n.startsWith("set") && a != null && a.length == 2) {
        params.byIndex.put((Integer) a[0], a[1]);
        return null;
      }
      if (n.equals("executeQuery")) {
        StringBuilder sb = new StringBuilder(proc).append('(');
        String sep = "";
        for (Object v : params.byIndex.values()) { sb.append(sep).append(v); sep = ", "; }
        calls.add(sb.append(')').toString());
        int count = seen.merge(proc, 1, Integer::sum);
        if (failures.containsKey(proc) && count > failAfter.getOrDefault(proc, 0)) throw failures.get(proc);
        Function<Params, List<Map<String, Object>>> f = procs.get(proc);
        return resultSet(f == null ? new ArrayList<>() : f.apply(params));
      }
      throw new UnsupportedOperationException("CallableStatement." + n);
    };
    return (CallableStatement) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{CallableStatement.class}, h);
  }

  private ResultSet resultSet(List<Map<String, Object>> rows) {
    int[] pos = {-1};
    InvocationHandler h = (proxy, m, a) -> {
      switch (m.getName()) {
        case "next": return ++pos[0] < rows.size();
        case "close": closedResultSets++; return null;
        case "getString": return (String) rows.get(pos[0]).get(a[0]);
        case "getInt": return ((Number) rows.get(pos[0]).get(a[0])).intValue();
        case "getDouble": return ((Number) rows.get(pos[0]).get(a[0])).doubleValue();
        case "getDate": return (java.sql.Date) rows.get(pos[0]).get(a[0]);
        default: throw new UnsupportedOperationException("ResultSet." + m.getName());
      }
    };
    return (ResultSet) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{ResultSet.class}, h);
  }
}
