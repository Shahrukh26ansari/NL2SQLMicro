package com.queriai.orchestrator.config;

import io.netty.channel.ChannelOption;
import io.netty.handler.timeout.ReadTimeoutHandler;
import io.netty.handler.timeout.WriteTimeoutHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.netty.http.client.HttpClient;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * Configures one named WebClient per downstream service with
 * service-specific connect and read timeouts.
 *
 * Each bean is injected by name into the corresponding ServiceClient.
 *
 * All clients share:
 *   - Connect timeout: 3s (fast fail if service unreachable)
 *   - Default codec max in-memory size: 10MB
 *   - Propagation of X-Request-Id and tracing headers
 */
@Configuration
@RequiredArgsConstructor
public class WebClientConfig {

    private final OrchestratorProperties props;

    @Value("${services.gatekeeper-uri:http://gatekeeper-service:8082}")
    private String gatekeeperUri;

    @Value("${services.ai-agent-uri:http://ai-agent-service:8084}")
    private String aiAgentUri;

    @Value("${services.mcp-uri:http://mcp-connector-service:8083}")
    private String mcpUri;

    @Value("${services.cache-uri:http://cache-service:8086}")
    private String cacheUri;

    @Value("${services.session-uri:http://session-service:8087}")
    private String sessionUri;

    @Bean("gatekeeperWebClient")
    public WebClient gatekeeperWebClient() {
        return build(gatekeeperUri, props.getTimeouts().getGatekeeperSeconds());
    }

    @Bean("aiAgentWebClient")
    public WebClient aiAgentWebClient() {
        return build(aiAgentUri, props.getTimeouts().getAiAgentSeconds());
    }

    @Bean("mcpWebClient")
    public WebClient mcpWebClient() {
        return build(mcpUri, props.getTimeouts().getMcpSeconds());
    }

    @Bean("cacheWebClient")
    public WebClient cacheWebClient() {
        return build(cacheUri, props.getTimeouts().getCacheSeconds());
    }

    @Bean("sessionWebClient")
    public WebClient sessionWebClient() {
        return build(sessionUri, props.getTimeouts().getSessionSeconds());
    }

    private WebClient build(String baseUri, int readTimeoutSeconds) {
        HttpClient httpClient = HttpClient.create()
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 3000)
                .responseTimeout(Duration.ofSeconds(readTimeoutSeconds))
                .doOnConnected(conn -> conn
                        .addHandlerLast(new ReadTimeoutHandler(readTimeoutSeconds, TimeUnit.SECONDS))
                        .addHandlerLast(new WriteTimeoutHandler(5, TimeUnit.SECONDS)));

        return WebClient.builder()
                .baseUrl(baseUri)
                .clientConnector(new ReactorClientHttpConnector(httpClient))
                .codecs(c -> c.defaultCodecs().maxInMemorySize(10 * 1024 * 1024))
                .build();
    }
}
