package com.yitinsun.orders.persistence;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.yitinsun.orders.persistence.OrderStore.PutWrite;
import com.yitinsun.orders.persistence.OrderStore.StatusWrite;
import com.yitinsun.orders.persistence.OrderStore.StockWrite;
import com.yitinsun.orders.persistence.OrderStore.Write;

import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.CancellationReason;
import software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException;

public class InMemoryOrderStore implements OrderStore {

    private final Map<String, Map<String, AttributeValue>> items = new ConcurrentHashMap<>();
    private List<String> scriptedReasons;

    public void seedStock(String sku, int quantity) {
        String pk = OrderTable.stockPk(sku);
        items.putIfAbsent(key(pk, OrderTable.SK_STOCK), stored(pk, OrderTable.SK_STOCK, OrderTable.stockItem(quantity)));
    }

    public void save(String pk, String sk, Map<String, AttributeValue> attributes) {
        items.put(key(pk, sk), stored(pk, sk, attributes));
    }

    public void failNextTransaction(List<String> reasonCodes) {
        scriptedReasons = List.copyOf(reasonCodes);
    }

    public int countPkPrefix(String prefix) {
        int count = 0;
        for (String key : items.keySet()) {
            if (key.startsWith(prefix)) {
                count++;
            }
        }
        return count;
    }

    @Override
    public void transact(List<Write> writes) {
        synchronized (items) {
            if (scriptedReasons != null) {
                List<String> codes = scriptedReasons;
                scriptedReasons = null;
                throw cancelled(codes);
            }
            List<String> codes = new ArrayList<>();
            boolean failed = false;
            for (Write write : writes) {
                String code = check(write);
                codes.add(code);
                if (!"None".equals(code)) {
                    failed = true;
                }
            }
            if (failed) {
                throw cancelled(codes);
            }
            for (Write write : writes) {
                apply(write);
            }
        }
    }

    @Override
    public Map<String, AttributeValue> get(String pk, String sk) {
        Map<String, AttributeValue> item = items.get(key(pk, sk));
        if (item == null) {
            return null;
        }
        return new HashMap<>(item);
    }

    @Override
    public List<Map<String, AttributeValue>> query(String pk) {
        List<Map<String, AttributeValue>> found = new ArrayList<>();
        for (Map<String, AttributeValue> item : items.values()) {
            if (pk.equals(item.get("pk").s())) {
                found.add(new HashMap<>(item));
            }
        }
        found.sort(Comparator.comparing(item -> item.get("sk").s()));
        return found;
    }

    @Override
    public void delete(String pk, String sk) {
        items.remove(key(pk, sk));
    }

    @Override
    public boolean claim(String pk, String sk, long nowEpochSeconds, long timeoutSeconds) {
        synchronized (items) {
            Map<String, AttributeValue> item = items.get(key(pk, sk));
            if (item == null) {
                return false;
            }
            AttributeValue claimed = item.get("claimed_at");
            if (claimed != null && claimed.n() != null) {
                long at = Long.parseLong(claimed.n());
                if (nowEpochSeconds - at < timeoutSeconds) {
                    return false;
                }
            }
            item.put("claimed_at", AttributeValue.fromN(Long.toString(nowEpochSeconds)));
            return true;
        }
    }

    @Override
    public void ping() {
        // In-memory stand-in is up for as long as the process is up.
    }

    private String check(Write write) {
        Map<String, AttributeValue> current = items.get(key(write.pk(), write.sk()));
        if (write instanceof PutWrite) {
            return current == null ? "None" : "ConditionalCheckFailed";
        }
        if (write instanceof StatusWrite status) {
            if (current == null
                    || !status.expectedStatus().equals(current.get("status").s())
                    || Long.parseLong(current.get("version").n()) != status.expectedVersion()) {
                return "ConditionalCheckFailed";
            }
            return "None";
        }
        StockWrite stock = (StockWrite) write;
        if (current == null) {
            return "ConditionalCheckFailed";
        }
        int quantity = Integer.parseInt(current.get("quantity").n());
        if (stock.minimum() != null && quantity < stock.minimum()) {
            return "ConditionalCheckFailed";
        }
        return "None";
    }

    private void apply(Write write) {
        if (write instanceof PutWrite put) {
            items.put(key(put.pk(), put.sk()), stored(put.pk(), put.sk(), put.attributes()));
            return;
        }
        Map<String, AttributeValue> current = items.get(key(write.pk(), write.sk()));
        if (write instanceof StatusWrite status) {
            current.put("status", AttributeValue.fromS(status.nextStatus()));
            current.put("version", AttributeValue.fromN(Long.toString(status.nextVersion())));
            current.put("updated_at", AttributeValue.fromS(status.updatedAt()));
            return;
        }
        StockWrite stock = (StockWrite) write;
        int quantity = Integer.parseInt(current.get("quantity").n());
        current.put("quantity", AttributeValue.fromN(Integer.toString(quantity + stock.delta())));
    }

    private static Map<String, AttributeValue> stored(String pk, String sk, Map<String, AttributeValue> attributes) {
        Map<String, AttributeValue> copy = new HashMap<>(attributes);
        copy.put("pk", AttributeValue.fromS(pk));
        copy.put("sk", AttributeValue.fromS(sk));
        return copy;
    }

    private static String key(String pk, String sk) {
        return pk + "|" + sk;
    }

    private static TransactionCanceledException cancelled(List<String> codes) {
        List<CancellationReason> reasons = codes.stream()
                .map(code -> CancellationReason.builder().code(code).build())
                .toList();
        return TransactionCanceledException.builder()
                .message("Transaction cancelled")
                .statusCode(400)
                .cancellationReasons(reasons)
                .build();
    }
}
