package codes.fsk.ask.support;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.hibernate.resource.jdbc.spi.StatementInspector;

public class SqlStatementCounter implements StatementInspector {

    private static final AtomicBoolean RECORDING = new AtomicBoolean();
    private static final List<String> STATEMENTS = new ArrayList<>();

    @Override
    public String inspect(String sql) {
        if (RECORDING.get()) {
            synchronized (STATEMENTS) {
                STATEMENTS.add(sql);
            }
        }
        return sql;
    }

    public static void start() {
        synchronized (STATEMENTS) {
            STATEMENTS.clear();
        }
        RECORDING.set(true);
    }

    public static List<String> stop() {
        RECORDING.set(false);
        synchronized (STATEMENTS) {
            return List.copyOf(STATEMENTS);
        }
    }
}
