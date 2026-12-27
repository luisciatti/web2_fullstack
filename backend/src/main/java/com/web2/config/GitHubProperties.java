package com.web2.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Credenciais do GitHub OAuth App. Sem client-id configurado, os endpoints de
 * conexão respondem 503 e o frontend mostra instruções em vez do botão.
 */
@ConfigurationProperties(prefix = "app.github")
public record GitHubProperties(
        String clientId,
        String clientSecret,
        String redirectUri,
        String webhookSecret) {

    public boolean configurado() {
        return clientId != null && !clientId.isBlank()
                && clientSecret != null && !clientSecret.isBlank();
    }

    public boolean webhookConfigurado() {
        return webhookSecret != null && !webhookSecret.isBlank();
    }
}
