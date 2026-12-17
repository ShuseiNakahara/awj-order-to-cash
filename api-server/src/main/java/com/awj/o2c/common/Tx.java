package com.awj.o2c.common;

import java.util.function.Supplier;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs work in a transaction and binds the caller to the database session
 * (SET LOCAL app.principal), so triggers stamp created_by / updated_by and the
 * status history with the real actor. Transaction-local: safe with pooling.
 */
@Component
public class Tx {
    private final TransactionTemplate template;
    private final JdbcClient jdbc;

    public Tx(TransactionTemplate template, JdbcClient jdbc) {
        this.template = template;
        this.jdbc = jdbc;
    }

    public <T> T run(Supplier<T> work) {
        String principal = CurrentPrincipal.get().name();
        return template.execute(status -> {
            jdbc.sql("SELECT set_config('app.principal', :p, true)").param("p", principal).query().singleValue();
            return work.get();
        });
    }

    public <T> T read(Supplier<T> work) {
        return template.execute(status -> work.get());
    }
}
