package GuptaCycle.org.Shrinath.Config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.bind.early", havingValue = "true")
public class ContainerPortConfig {
    @Bean
    WebServerFactoryCustomizer<TomcatServletWebServerFactory> bindDuringInitialization() {
        // Reserve the HTTP socket before JPA starts. Use GET /api/Home for HTTP readiness.
        return factory -> factory.addConnectorCustomizers(connector ->
                connector.setProperty("bindOnInit", "true"));
    }
}
