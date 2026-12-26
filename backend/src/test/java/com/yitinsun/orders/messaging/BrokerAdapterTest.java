package com.yitinsun.orders.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Map;

import org.junit.jupiter.api.Test;

import com.yitinsun.orders.config.ParameterStoreConfig;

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

class BrokerAdapterTest {

    @Test
    void sqsAndSnsUseTheSdkRequestTypes() {
        SqsClient sqs = mock(SqsClient.class);
        when(sqs.sendMessage(any(SendMessageRequest.class))).thenReturn(SendMessageResponse.builder().build());
        when(sqs.receiveMessage(any(ReceiveMessageRequest.class))).thenReturn(ReceiveMessageResponse.builder()
                .messages(
                        Message.builder().body("{}").receiptHandle("r1").build(),
                        Message.builder()
                                .body("{}")
                                .receiptHandle("r2")
                                .attributes(Map.of(MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT, "3"))
                                .build())
                .build());
        when(sqs.deleteMessage(any(DeleteMessageRequest.class))).thenReturn(DeleteMessageResponse.builder().build());
        when(sqs.changeMessageVisibility(any(ChangeMessageVisibilityRequest.class)))
                .thenReturn(ChangeMessageVisibilityResponse.builder().build());
        when(sqs.getQueueAttributes(any(GetQueueAttributesRequest.class)))
                .thenReturn(GetQueueAttributesResponse.builder().build());

        SqsOrderQueue queue = new SqsOrderQueue(sqs, "http://local/orders.fifo");
        queue.send("order-1", "event-1", "{}");
        assertEquals(2, queue.receive(10).size());
        assertEquals(1, queue.receive(10).get(0).receiveCount());
        queue.delete("r1");
        queue.changeVisibility("r1", 2);
        queue.ping();

        SnsClient sns = mock(SnsClient.class);
        when(sns.publish(any(PublishRequest.class))).thenReturn(PublishResponse.builder().build());
        new SnsOrderNotifier(sns, "arn:local:order-status").publish("order-1", "event-1", "{}");
    }

    @Test
    void parameterLoadRejectsABlankValue() {
        SsmClient ssm = mock(SsmClient.class);
        when(ssm.getParameter(any(GetParameterRequest.class))).thenReturn(GetParameterResponse.builder()
                .parameter(Parameter.builder().value("local-unused").build())
                .build());
        assertEquals("local-unused", new ParameterStoreConfig().paymentApiKey(ssm, "PAYMENT_API_KEY_PARAMETER"));

        when(ssm.getParameter(any(GetParameterRequest.class))).thenReturn(GetParameterResponse.builder()
                .parameter(Parameter.builder().value(" ").build())
                .build());
        assertThrows(IllegalStateException.class,
                () -> new ParameterStoreConfig().paymentApiKey(ssm, "PAYMENT_API_KEY_PARAMETER"));
    }
}
