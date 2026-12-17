package com.awj.o2c;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Collects every HTTP exchange made by integration tests so the contract test can validate them. */
public final class ContractRecorder {
    public record Exchange(String method, String path, IntegrationTestBase.Res res) {}

    public static final List<Exchange> EXCHANGES = new CopyOnWriteArrayList<>();

    private ContractRecorder() {}

    static void record(String method, String path, IntegrationTestBase.Res res) {
        EXCHANGES.add(new Exchange(method, path, res));
    }
}
