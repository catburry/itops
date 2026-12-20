package com.itops.agent.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * AI 服务客户端：连接 Python AI 服务，读取超时覆盖本地大模型推理耗时。
 */
@Configuration
public class AiConfig {

    @Bean
    public RestClient aiRestClient(
            @Value("${ai.base-url:http://127.0.0.1:8000}") String baseUrl,
            @Value("${ai.connect-timeout-ms:2000}") int connectTimeout,
            @Value("${ai.read-timeout-ms:30000}") int readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        return RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }
}
