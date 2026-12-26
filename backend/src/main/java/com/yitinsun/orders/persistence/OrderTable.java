package com.yitinsun.orders.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.yitinsun.orders.api.OrderItem;
import com.yitinsun.orders.api.OrderRequest;
import com.yitinsun.orders.api.OrderResponse;
import com.yitinsun.orders.domain.Order;
import com.yitinsun.orders.domain.OrderStatus;

import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

public final class OrderTable {

    public static final String SK_ORDER = "ORDER";
    public static final String SK_IDEM = "IDEM";
    public static final String SK_EVENT = "EVENT";
    public static final String SK_STOCK = "STOCK";
    public static final String PK_OUTBOX = "OUTBOX";
    public static final String EVENT_TERMINAL = "TerminalStatus";

    private static final DateTimeFormatter SORT_TIME = DateTimeFormatter
            .ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSSSSS'Z'")
            .withZone(ZoneOffset.UTC);

    private OrderTable() {
    }

    public static String orderPk(UUID orderId) {
        return "ORDER#" + orderId;
    }

    public static String idemPk(String key) {
        return "IDEM#" + key;
    }

    public static String eventPk(String eventId) {
        return "EVENT#" + eventId;
    }

    public static String stockPk(String sku) {
        return "STOCK#" + sku;
    }

    public static String outboxSk(Instant createdAt, UUID eventId) {
        return SORT_TIME.format(createdAt) + "#" + eventId;
    }

    public static Map<String, AttributeValue> orderItem(UUID orderId, OrderRequest request, Instant now) {
        Map<String, AttributeValue> item = new HashMap<>();
        item.put("status", AttributeValue.fromS(OrderStatus.PENDING.name()));
        item.put("version", AttributeValue.fromN("1"));
        item.put("customer_id", AttributeValue.fromS(request.customerId()));
        item.put("currency", AttributeValue.fromS(request.currency()));
        item.put("total_amount", AttributeValue.fromS(request.total().toPlainString()));
        item.put("items", lines(request.items()));
        String stamp = now.toString();
        item.put("created_at", AttributeValue.fromS(stamp));
        item.put("updated_at", AttributeValue.fromS(stamp));
        return item;
    }

    public static Map<String, AttributeValue> idempotencyItem(
            String requestHash, String responseBody, long expiresAtEpochSeconds) {
        Map<String, AttributeValue> item = new HashMap<>();
        item.put("request_hash", AttributeValue.fromS(requestHash));
        item.put("response_status", AttributeValue.fromN("202"));
        item.put("response_body", AttributeValue.fromS(responseBody));
        item.put("expires_at", AttributeValue.fromN(Long.toString(expiresAtEpochSeconds)));
        return item;
    }

    public static Map<String, AttributeValue> outboxItem(
            String eventId, String eventType, String orderId, String payload) {
        Map<String, AttributeValue> item = new HashMap<>();
        item.put("event_id", AttributeValue.fromS(eventId));
        item.put("event_type", AttributeValue.fromS(eventType));
        item.put("order_id", AttributeValue.fromS(orderId));
        item.put("payload", AttributeValue.fromS(payload));
        return item;
    }

    public static Map<String, AttributeValue> inboxItem(String orderId, String appliedAt) {
        Map<String, AttributeValue> item = new HashMap<>();
        item.put("order_id", AttributeValue.fromS(orderId));
        item.put("applied_at", AttributeValue.fromS(appliedAt));
        return item;
    }

    public static Map<String, AttributeValue> stockItem(int quantity) {
        return new HashMap<>(Map.of("quantity", AttributeValue.fromN(Integer.toString(quantity))));
    }

    public static Order readOrder(Map<String, AttributeValue> item) {
        UUID orderId = UUID.fromString(item.get("pk").s().substring("ORDER#".length()));
        List<Order.OrderLine> lines = new ArrayList<>();
        for (AttributeValue value : item.get("items").l()) {
            Map<String, AttributeValue> line = value.m();
            lines.add(new Order.OrderLine(
                    line.get("sku").s(),
                    Integer.parseInt(line.get("quantity").n()),
                    new BigDecimal(line.get("unitPrice").s())));
        }
        return new Order(
                orderId,
                OrderStatus.valueOf(item.get("status").s()),
                Long.parseLong(item.get("version").n()),
                item.get("customer_id").s(),
                item.get("currency").s(),
                new BigDecimal(item.get("total_amount").s()),
                List.copyOf(lines));
    }

    public static OrderResponse toResponse(Order order) {
        List<OrderItem> items = order.items().stream()
                .map(line -> new OrderItem(line.sku(), line.quantity(), line.unitPrice().toPlainString()))
                .toList();
        return new OrderResponse(
                order.orderId().toString(),
                order.status(),
                order.customerId(),
                order.currency(),
                order.totalAmount().toPlainString(),
                items);
    }

    private static AttributeValue lines(List<OrderItem> items) {
        List<AttributeValue> values = new ArrayList<>();
        for (OrderItem item : items) {
            values.add(AttributeValue.fromM(Map.of(
                    "sku", AttributeValue.fromS(item.sku()),
                    "quantity", AttributeValue.fromN(Integer.toString(item.quantity())),
                    "unitPrice", AttributeValue.fromS(item.unitPrice()))));
        }
        return AttributeValue.fromL(values);
    }
}
