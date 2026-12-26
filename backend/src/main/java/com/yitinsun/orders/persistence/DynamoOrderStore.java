package com.yitinsun.orders.persistence;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.yitinsun.orders.persistence.OrderStore.PutWrite;
import com.yitinsun.orders.persistence.OrderStore.StatusWrite;
import com.yitinsun.orders.persistence.OrderStore.StockWrite;
import com.yitinsun.orders.persistence.OrderStore.Write;

import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.DeleteItemRequest;
import software.amazon.awssdk.services.dynamodb.model.DescribeTableRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.Put;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsRequest;
import software.amazon.awssdk.services.dynamodb.model.Update;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;

public class DynamoOrderStore implements OrderStore {

    private final DynamoDbClient dynamoDb;
    private final String tableName;

    public DynamoOrderStore(DynamoDbClient dynamoDb, String tableName) {
        this.dynamoDb = dynamoDb;
        this.tableName = tableName;
    }

    @Override
    public void transact(List<Write> writes) {
        List<TransactWriteItem> items = new ArrayList<>();
        for (Write write : writes) {
            items.add(toItem(write));
        }
        dynamoDb.transactWriteItems(TransactWriteItemsRequest.builder().transactItems(items).build());
    }

    @Override
    public Map<String, AttributeValue> get(String pk, String sk) {
        Map<String, AttributeValue> item = dynamoDb.getItem(GetItemRequest.builder()
                .tableName(tableName)
                .key(key(pk, sk))
                .consistentRead(true)
                .build()).item();
        if (item == null || item.isEmpty()) {
            return null;
        }
        return item;
    }

    @Override
    public List<Map<String, AttributeValue>> query(String pk) {
        QueryRequest request = QueryRequest.builder()
                .tableName(tableName)
                .keyConditionExpression("pk = :pk")
                .expressionAttributeValues(Map.of(":pk", AttributeValue.fromS(pk)))
                .build();
        return dynamoDb.query(request).items();
    }

    @Override
    public void delete(String pk, String sk) {
        dynamoDb.deleteItem(DeleteItemRequest.builder().tableName(tableName).key(key(pk, sk)).build());
    }

    @Override
    public boolean claim(String pk, String sk, long nowEpochSeconds, long timeoutSeconds) {
        long stale = nowEpochSeconds - timeoutSeconds;
        try {
            dynamoDb.updateItem(UpdateItemRequest.builder()
                    .tableName(tableName)
                    .key(key(pk, sk))
                    .conditionExpression("attribute_not_exists(claimed_at) OR claimed_at < :stale")
                    .updateExpression("SET claimed_at = :now")
                    .expressionAttributeValues(Map.of(
                            ":stale", AttributeValue.fromN(Long.toString(stale)),
                            ":now", AttributeValue.fromN(Long.toString(nowEpochSeconds))))
                    .build());
            return true;
        } catch (ConditionalCheckFailedException ex) {
            return false;
        }
    }

    @Override
    public void ping() {
        dynamoDb.describeTable(DescribeTableRequest.builder().tableName(tableName).build());
    }

    private TransactWriteItem toItem(Write write) {
        if (write instanceof PutWrite put) {
            return TransactWriteItem.builder()
                    .put(Put.builder()
                            .tableName(tableName)
                            .item(withKeys(put.pk(), put.sk(), put.attributes()))
                            .conditionExpression("attribute_not_exists(pk)")
                            .build())
                    .build();
        }
        if (write instanceof StatusWrite status) {
            Map<String, AttributeValue> values = new HashMap<>();
            values.put(":expected", AttributeValue.fromS(status.expectedStatus()));
            values.put(":version", AttributeValue.fromN(Long.toString(status.expectedVersion())));
            values.put(":status", AttributeValue.fromS(status.nextStatus()));
            values.put(":nextVersion", AttributeValue.fromN(Long.toString(status.nextVersion())));
            values.put(":updated", AttributeValue.fromS(status.updatedAt()));
            return TransactWriteItem.builder()
                    .update(Update.builder()
                            .tableName(tableName)
                            .key(key(status.pk(), status.sk()))
                            .conditionExpression("#status = :expected AND version = :version")
                            .updateExpression("SET #status = :status, version = :nextVersion, updated_at = :updated")
                            .expressionAttributeNames(Map.of("#status", "status"))
                            .expressionAttributeValues(values)
                            .build())
                    .build();
        }
        StockWrite stock = (StockWrite) write;
        Map<String, AttributeValue> values = new HashMap<>();
        values.put(":delta", AttributeValue.fromN(Integer.toString(Math.abs(stock.delta()))));
        Update.Builder update = Update.builder()
                .tableName(tableName)
                .key(key(stock.pk(), stock.sk()));
        if (stock.delta() < 0) {
            values.put(":requested", AttributeValue.fromN(Integer.toString(stock.minimum())));
            update.conditionExpression("quantity >= :requested")
                    .updateExpression("SET quantity = quantity - :delta");
        } else {
            update.conditionExpression("attribute_exists(pk)")
                    .updateExpression("SET quantity = quantity + :delta");
        }
        update.expressionAttributeValues(values);
        return TransactWriteItem.builder().update(update.build()).build();
    }

    private static Map<String, AttributeValue> withKeys(
            String pk, String sk, Map<String, AttributeValue> attributes) {
        Map<String, AttributeValue> item = new HashMap<>(attributes);
        item.put("pk", AttributeValue.fromS(pk));
        item.put("sk", AttributeValue.fromS(sk));
        return item;
    }

    private static Map<String, AttributeValue> key(String pk, String sk) {
        return Map.of("pk", AttributeValue.fromS(pk), "sk", AttributeValue.fromS(sk));
    }
}
