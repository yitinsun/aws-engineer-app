package com.yitinsun.orders.persistence;

import java.util.List;
import java.util.Map;

import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

public interface OrderStore {

    void transact(List<Write> writes);

    Map<String, AttributeValue> get(String pk, String sk);

    List<Map<String, AttributeValue>> query(String pk);

    void delete(String pk, String sk);

    boolean claim(String pk, String sk, long nowEpochSeconds, long timeoutSeconds);

    void ping();

    sealed interface Write permits PutWrite, StatusWrite, StockWrite {
        String pk();

        String sk();
    }

    record PutWrite(String pk, String sk, Map<String, AttributeValue> attributes) implements Write {
    }

    record StatusWrite(
            String pk,
            String sk,
            String expectedStatus,
            long expectedVersion,
            String nextStatus,
            long nextVersion,
            String updatedAt) implements Write {
    }

    record StockWrite(String pk, String sk, int delta, Integer minimum) implements Write {
    }
}
