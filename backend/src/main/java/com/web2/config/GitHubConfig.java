package com.web2.config;

import com.web2.github.CriptografiaToken;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration
@EnableConfigurationProperties(GitHubProperties.class)
public class GitHubConfig {

    // Deriva a chave de cifragem do token GitHub do próprio JWT_SECRET (obrigatório).
    @Bean
    public CriptografiaToken criptografiaToken(Environment environment) {
        return new CriptografiaToken(
                environment.getProperty("app.jwt.secret", ""));
    }
}
