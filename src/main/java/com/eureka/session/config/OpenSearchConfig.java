package com.eureka.session.config;

import org.apache.http.HttpHost;
import org.apache.http.auth.AuthScope;
import org.apache.http.auth.UsernamePasswordCredentials;
import org.apache.http.impl.client.BasicCredentialsProvider;
import org.opensearch.client.RestClient;
import org.opensearch.client.RestClientBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

@Configuration
public class OpenSearchConfig {

    @Bean
    public RestClient openSearchRestClient(AppProperties props) {
        HttpHost host = new HttpHost(
                props.getOpensearchHost(),
                props.getOpensearchPort(),
                props.isOpensearchUseSsl() ? "https" : "http"
        );

        RestClientBuilder builder = RestClient.builder(host);

        if (StringUtils.hasText(props.getOpensearchUsername())) {
            BasicCredentialsProvider credentialsProvider = new BasicCredentialsProvider();
            credentialsProvider.setCredentials(
                    AuthScope.ANY,
                    new UsernamePasswordCredentials(props.getOpensearchUsername(), props.getOpensearchPassword())
            );
            builder.setHttpClientConfigCallback(
                    b -> b.setDefaultCredentialsProvider(credentialsProvider)
            );
        }

        return builder.build();
    }
}
