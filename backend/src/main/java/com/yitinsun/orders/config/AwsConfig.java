package com.yitinsun.orders.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.ssm.SsmClient;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;

import com.yitinsun.orders.messaging.OrderNotifier;
import com.yitinsun.orders.messaging.OrderQueue;
import com.yitinsun.orders.messaging.SnsOrderNotifier;
import com.yitinsun.orders.messaging.SqsOrderQueue;
import com.yitinsun.orders.persistence.DynamoOrderStore;
import com.yitinsun.orders.persistence.OrderStore;

@Configuration
@Profile("!local")
public class AwsConfig {

    @Bean
    DynamoDbClient dynamoDbClient(@Value("${aws.region}") String region) {
        return DynamoDbClient.builder()
                .region(Region.of(region))
                .credentialsProvider(DefaultCredentialsProvider.create())
                .build();
    }

    @Bean
    SqsClient sqsClient(@Value("${aws.region}") String region) {
        return SqsClient.builder()
                .region(Region.of(region))
                .credentialsProvider(DefaultCredentialsProvider.create())
                .build();
    }

    @Bean
    SnsClient snsClient(@Value("${aws.region}") String region) {
        return SnsClient.builder()
                .region(Region.of(region))
                .credentialsProvider(DefaultCredentialsProvider.create())
                .build();
    }

    @Bean
    SsmClient ssmClient(@Value("${aws.region}") String region) {
        return SsmClient.builder()
                .region(Region.of(region))
                .credentialsProvider(DefaultCredentialsProvider.create())
                .build();
    }

    @Bean
    OrderStore orderStore(DynamoDbClient dynamoDb, @Value("${order.table-name}") String tableName) {
        return new DynamoOrderStore(dynamoDb, tableName);
    }

    @Bean
    OrderQueue orderQueue(SqsClient sqs, @Value("${order.queue-url}") String queueUrl) {
        return new SqsOrderQueue(sqs, queueUrl);
    }

    @Bean
    OrderNotifier orderNotifier(SnsClient sns, @Value("${order.status-topic-arn}") String topicArn) {
        return new SnsOrderNotifier(sns, topicArn);
    }
}
