package com.web2.github;

import java.util.Map;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.web2.config.GitHubProperties;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Webhook público do GitHub (X-Hub-Signature-256 via GITHUB_WEBHOOK_SECRET).
 * Em um push no repositório vinculado, re-parseia os .java e atualiza a UML
 * dos projetos associados — deleções e edições feitas direto no GitHub chegam
 * de volta ao diagrama.
 */
@RestController
@RequestMapping("/api/webhooks/github")
public class GitHubWebhookControlador {

    private final GitHubProperties props;
    private final GitHubServico servico;
    private final ObjectMapper mapper = new ObjectMapper();

    public GitHubWebhookControlador(GitHubProperties props, GitHubServico servico) {
        this.props = props;
        this.servico = servico;
    }

    @PostMapping
    public Map<String, Object> receber(
            @RequestHeader(value = "X-Hub-Signature-256", required = false) String assinatura,
            @RequestHeader(value = "X-GitHub-Event", defaultValue = "ping") String evento,
            @RequestBody String corpo) {

        if (!props.webhookConfigurado()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Webhook não configurado (defina GITHUB_WEBHOOK_SECRET)");
        }

        // assinatura inválida = 403, nunca revela detalhes
        if (!GitHubServico.assinaturaValida(corpo, assinatura, props.webhookSecret())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Assinatura inválida");
        }

        if ("ping".equals(evento)) {
            return Map.of("ok", true);
        }

        if (!"push".equals(evento)) {
            return Map.of("ok", true, "ignorado", evento);
        }

        try {
            JsonNode payload = mapper.readTree(corpo);
            String repositorio = payload.path("repository").path("full_name").asText("");

            if (repositorio.isBlank()) {
                return Map.of("ok", true);
            }

            int atualizados = servico.sincronizarPorWebhook(repositorio);
            return Map.of("ok", true, "projetosAtualizados", atualizados);
        } catch (Exception e) {
            // GitHub faz retry em 2xx apenas; qualquer erro de parse responde 200
            // para não gerar loop de retries com payload que não conseguimos ler.
            return Map.of("ok", false, "erro", "payload inválido");
        }
    }
}
