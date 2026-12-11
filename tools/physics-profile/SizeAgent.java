import java.lang.instrument.Instrumentation;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.IdentityHashMap;

public final class SizeAgent {
    private static Instrumentation agent;

    public static void premain(String ignored, Instrumentation instrumentation) {
        agent = instrumentation;
    }

    public static long bytes(Object root) throws IllegalAccessException {
        IdentityHashMap<Object,Boolean> seen = new IdentityHashMap<>();
        ArrayDeque<Object> pending = new ArrayDeque<>();
        pending.add(root);
        long total = 0;
        while (!pending.isEmpty()) {
            Object value = pending.removeLast();
            if (seen.put(value, Boolean.TRUE) != null) continue;
            total += agent.getObjectSize(value);
            Class<?> type = value.getClass();
            if (type.isArray()) {
                if (!type.getComponentType().isPrimitive())
                    for (int i = 0; i < Array.getLength(value); i++) add(pending, Array.get(value, i));
            } else if (!(value instanceof Number) && !(value instanceof Boolean) && !(value instanceof Enum<?>)) {
                for (; type != null; type = type.getSuperclass())
                    for (Field f : type.getDeclaredFields()) {
                        if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                        f.setAccessible(true);
                        add(pending, f.get(value));
                    }
            }
        }
        return total;
    }

    private static void add(ArrayDeque<Object> pending, Object value) {
        if (value != null) pending.add(value);
    }
}
