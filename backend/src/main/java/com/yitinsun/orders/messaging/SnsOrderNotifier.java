package com.yitinsun.orders.messaging;

import software.amazon.awssdk.services.sns.SnsClient;

public class SnsOrderNotifier implements OrderNotifier {

    private final SnsClient sns;
    private final String topicArn;

    public SnsOrderNotifier(SnsClient sns, String topicArn) {
        this.sns = sns;
        this.topicArn = topicArn;
    }

    @Override
    public void publish(String orderId, String eventId, String body) {
        sns.publish(software.amazon.awssdk.services.sns.model.PublishRequest.builder()
                .topicArn(topicArn)
                .message(body)
                .build());
    }
}
