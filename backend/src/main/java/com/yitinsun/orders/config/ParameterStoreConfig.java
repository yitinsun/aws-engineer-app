package com.yitinsun.orders.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import software.amazon.awssdk.services.ssm.SsmClient;

@Configuration
@Profile("!local")
public class ParameterStoreConfig {

    @Bean
    public String paymentApiKey(SsmClient ssm, @Value("${order.payment-parameter-name}") String parameterName) {
        String value = ssm.getParameter(software.amazon.awssdk.services.ssm.model.GetParameterRequest.builder()
                        .name(parameterName)
                        .withDecryption(true)
                        .build())
                .parameter()
                .value();
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("PAYMENT_API_KEY_PARAMETER is empty");
        }
        return value;
    }
}
