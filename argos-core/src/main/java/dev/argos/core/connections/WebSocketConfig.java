package dev.argos.core.connections;

import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;

@Configuration
@EnableWebSocket
class WebSocketConfig implements WebSocketConfigurer {

    /** Endpoint Agents and Gateways connect to. */
    static final String PATH = "/agent";

    private final AgentSocketHandler handler;
    private final TokenHandshakeInterceptor tokenInterceptor;

    WebSocketConfig(AgentSocketHandler handler, TokenHandshakeInterceptor tokenInterceptor) {
        this.handler = handler;
        this.tokenInterceptor = tokenInterceptor;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(handler, PATH).addInterceptors(tokenInterceptor);
    }

    @Bean
    ServletServerContainerFactoryBean webSocketContainer() {
        ServletServerContainerFactoryBean container = new ServletServerContainerFactoryBean();
        // A batch of 500 events is well below this, and so is a blackbox recording with its replay, which travels
        // alone; the default of 8 KiB is not.
        container.setMaxTextMessageBufferSize(16 * 1024 * 1024);
        // Clients ping every 30 seconds.
        container.setMaxSessionIdleTimeout(Duration.ofMinutes(2).toMillis());
        return container;
    }
}
