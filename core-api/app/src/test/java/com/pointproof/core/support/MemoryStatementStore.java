package com.pointproof.core.support;

import com.pointproof.core.statement.StatementStore;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Keeps uploaded statements in memory instead of RustFS. */
public class MemoryStatementStore implements StatementStore {

    public final Map<String, byte[]> objects = new ConcurrentHashMap<>();

    @Override
    public void put(String key, byte[] pdf) {
        objects.put(key, pdf);
    }

    @Override
    public void delete(String key) {
        objects.remove(key);
    }
}
