package com.example.orderservice.config;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestFactory;

@Configuration
public class ProductHttpClientConfig {

    @Bean
    public ClientHttpRequestFactory productServiceRequestFactory(
            @Value("${oms.http.product.connect-timeout}") Duration connectTimeout,
            @Value("${oms.http.product.read-timeout}") Duration readTimeout) {

        HttpClientSettings settings = HttpClientSettings.defaults()
                .withTimeouts(connectTimeout, readTimeout);

        return ClientHttpRequestFactoryBuilder.detect()
                .build(settings);
    }
}