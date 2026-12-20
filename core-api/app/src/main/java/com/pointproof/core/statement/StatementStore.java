package com.pointproof.core.statement;

/** Where an uploaded statement waits for the parser. Objects expire on their own (lifecycle rule, F0 D11). */
public interface StatementStore {

    void put(String key, byte[] pdf);

    void delete(String key);
}
