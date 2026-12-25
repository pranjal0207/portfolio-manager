package unit;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import views.GUIView;

/** A GUIView that draws nothing: it records "method(args)" and returns canned values for getters. */
final class RecordingView {
  final List<String> events = new ArrayList<>();
  final Map<String, Object> returns = new HashMap<>();
  final GUIView view;

  RecordingView() {
    InvocationHandler h = (proxy, m, a) -> {
      StringBuilder e = new StringBuilder(m.getName()).append('(');
      for (int i = 0; a != null && i < a.length; i++) {
        e.append(i == 0 ? "" : ", ").append(a[i] instanceof Object[] ? Arrays.deepToString((Object[]) a[i]) : String.valueOf(a[i]));
      }
      events.add(e.append(')').toString());
      return returns.get(m.getName());
    };
    view = (GUIView) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{GUIView.class}, h);
  }

  boolean saw(String methodName) {
    for (String e : events) if (e.startsWith(methodName + "(")) return true;
    return false;
  }

  String last() { return events.isEmpty() ? null : events.get(events.size() - 1); }
}
