package com.yitinsun.orders.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.yitinsun.orders.persistence.OrderStore.PutWrite;
import com.yitinsun.orders.persistence.OrderStore.StatusWrite;
import com.yitinsun.orders.persistence.OrderStore.StockWrite;

import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.DeleteItemRequest;
import software.amazon.awssdk.services.dynamodb.model.DeleteItemResponse;
import software.amazon.awssdk.services.dynamodb.model.DescribeTableRequest;
import software.amazon.awssdk.services.dynamodb.model.DescribeTableResponse;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsRequest;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsResponse;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemResponse;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.model.PublishRequest;
import software.amazon.awssdk.services.sns.model.PublishResponse;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.ChangeMessageVisibilityRequest;
import software.amazon.awssdk.services.sqs.model.ChangeMessageVisibilityResponse;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.DeleteMessageResponse;
import software.amazon.awssdk.services.sqs.model.GetQueueAttributesRequest;
import software.amazon.awssdk.services.sqs.model.GetQueueAttributesResponse;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.MessageSystemAttributeName;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageResponse;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageResponse;
import software.amazon.awssdk.services.ssm.SsmClient;
import software.amazon.awssdk.services.ssm.model.GetParameterRequest;
import software.amazon.awssdk.services.ssm.model.GetParameterResponse;
import software.amazon.awssdk.services.ssm.model.Parameter;

class DynamoOrderStoreTest {

    @Test
    void mapsWritesAndReadsWithoutCallingAws() {
        DynamoDbClient dynamo = mock(DynamoDbClient.class);
        when(dynamo.transactWriteItems(any(TransactWriteItemsRequest.class)))
                .thenReturn(TransactWriteItemsResponse.builder().build());
        when(dynamo.getItem(any(GetItemRequest.class)))
                .thenReturn(GetItemResponse.builder()
                        .item(Map.of("status", AttributeValue.fromS("PENDING")))
                        .build())
                .thenReturn(GetItemResponse.builder().build());
        when(dynamo.query(any(QueryRequest.class))).thenReturn(QueryResponse.builder().items(List.of()).build());
        when(dynamo.deleteItem(any(DeleteItemRequest.class))).thenReturn(DeleteItemResponse.builder().build());
        when(dynamo.updateItem(any(UpdateItemRequest.class)))
                .thenReturn(UpdateItemResponse.builder().build())
                .thenThrow(ConditionalCheckFailedException.builder().message("claimed").statusCode(400).build());
        when(dynamo.describeTable(any(DescribeTableRequest.class)))
                .thenReturn(DescribeTableResponse.builder().build());

        DynamoOrderStore store = new DynamoOrderStore(dynamo, "orders");
        store.transact(List.of(
                new PutWrite("IDEM#k", "IDEM", Map.of("request_hash", AttributeValue.fromS("h"))),
                new StatusWrite("ORDER#1", "ORDER", "PENDING", 1, "RESERVED", 2, "now"),
                new StockWrite("STOCK#SKU-1", "STOCK", -1, 1),
                new StockWrite("STOCK#SKU-1", "STOCK", 1, null)));
        assertEquals("PENDING", store.get("ORDER#1", "ORDER").get("status").s());
        assertNull(store.get("ORDER#missing", "ORDER"));
        assertTrue(store.query("OUTBOX").isEmpty());
        store.delete("OUTBOX", "sk");
        assertTrue(store.claim("OUTBOX", "sk", 100, 30));
        assertFalse(store.claim("OUTBOX", "sk", 100, 30));
        store.ping();

        ArgumentCaptor<TransactWriteItemsRequest> captor = ArgumentCaptor.forClass(TransactWriteItemsRequest.class);
        verify(dynamo).transactWriteItems(captor.capture());
        String condition = captor.getValue().transactItems().get(0).put().conditionExpression();
        assertEquals("attribute_not_exists(pk)", condition);
        var statusUpdate = captor.getValue().transactItems().get(1).update();
        assertEquals("#status = :expected AND version = :version", statusUpdate.conditionExpression());
        assertEquals(
                "SET #status = :status, version = :nextVersion, updated_at = :updated",
                statusUpdate.updateExpression());
        assertEquals("status", statusUpdate.expressionAttributeNames().get("#status"));
    }
}
