package com.web2.github;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

/**
 * Cliente HTTP da API do GitHub v3 (REST). Usa apenas endpoints públicos:
 * OAuth, /user, /user/repos, /repos/**, /git/**.
 */
@Component
public class GitHubApiClient {

    private static final String API = "https://api.github.com";
    private static final String OAUTH = "https://github.com/login/oauth";

    private final RestTemplate http = new RestTemplate();

    /** Registro de um arquivo a commitar: caminho no repo + conteúdo textual. */
    public record ArquivoCommit(String caminho, String conteudo) {}

    /** Resultado do push: sha do commit criado. */
    public record ResultadoPush(String commitSha, String urlCommit, int arquivos) {}

    /** Conteúdo bruto de um arquivo do repo (texto). */
    public record ArquivoRemoto(String caminho, String conteudo) {}

    public record GitHubUsuario(String login, String nome) {}

    // --- OAuth ---

    public String trocarCodigoPorToken(String clientId, String clientSecret, String code, String redirectUri) {
        Map<String, String> corpo = new LinkedHashMap<>();
        corpo.put("client_id", clientId);
        corpo.put("client_secret", clientSecret);
        corpo.put("code", code);
        if (redirectUri != null && !redirectUri.isBlank()) {
            corpo.put("redirect_uri", redirectUri);
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE);

        JsonNode resposta;
        try {
            resposta = http.exchange(OAUTH + "/access_token",
                            org.springframework.http.HttpMethod.POST,
                            new org.springframework.http.HttpEntity<>(corpo, headers),
                            JsonNode.class)
                    .getBody();
        } catch (org.springframework.web.client.RestClientException e) {
            throw new IllegalStateException("Falha de comunicação com o GitHub: " + e.getMessage(), e);
        }

        if (resposta == null || resposta.hasNonNull("error")) {
            String erro = resposta == null ? "resposta vazia" : resposta.path("error_description").asText("erro desconhecido");
            throw new IllegalStateException("GitHub recusou a autorização: " + erro);
        }

        return resposta.path("access_token").asText("");
    }

    public GitHubUsuario buscarUsuarioAutenticado(String token) {
        JsonNode resposta = get(token, "/user");
        return new GitHubUsuario(
                resposta.path("login").asText(""),
                resposta.path("name").asText(""));
    }

    // --- Repositórios ---

    public boolean repositorioExiste(String token, String owner, String repo) {
        try {
            get(token, "/repos/" + owner + "/" + repo);
            return true;
        } catch (GitHubErro e) {
            if (e.status == 404) return false;
            throw e;
        }
    }

    public String criarRepositorio(String token, String nome, boolean privado, String descricao) {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("name", nome);
        corpo.put("private", privado);
        corpo.put("description", descricao == null ? "Gerado pelo DiagramCode" : descricao);
        corpo.put("auto_init", false);

        JsonNode resposta = post(token, "/user/repos", corpo);
        return resposta.path("full_name").asText(nome);
    }

    /**
     * Commita vários arquivos em UM único commit via Git Data API:
     * blobs → tree (com base na árvore atual) → commit → atualiza a ref.
     */
    public ResultadoPush pushArquivos(
            String token, String owner, String repo, String branch,
            List<ArquivoCommit> arquivos, String mensagemCommit) {

        String ref = obterRef(token, owner, repo, branch);
        String commitBase = ref;
        String treeBase = null;

        if (commitBase != null) {
            treeBase = get(token, "/repos/" + owner + "/" + repo + "/commits/" + commitBase)
                    .path("commit").path("tree").path("sha").asText(null);
        }

        List<Map<String, Object>> arvores = new ArrayList<>();
        for (ArquivoCommit arquivo : arquivos) {
            String blobSha = criarBlob(token, owner, repo, arquivo.conteudo());
            arvores.add(Map.of(
                    "path", arquivo.caminho(),
                    "mode", "100644",
                    "type", "blob",
                    "sha", blobSha));
        }

        Map<String, Object> corpoTree = new LinkedHashMap<>();
        if (treeBase != null) {
            corpoTree.put("base_tree", treeBase);
        }
        corpoTree.put("tree", arvores);
        String novaTree = post(token, "/repos/" + owner + "/" + repo + "/git/trees", corpoTree)
                .path("sha").asText();

        Map<String, Object> corpoCommit = new LinkedHashMap<>();
        corpoCommit.put("message", mensagemCommit);
        corpoCommit.put("tree", novaTree);
        corpoCommit.put("parents", commitBase == null ? List.of() : List.of(commitBase));

        JsonNode commit = post(token, "/repos/" + owner + "/" + repo + "/git/commits", corpoCommit);
        String commitSha = commit.path("sha").asText();
        String urlCommit = commit.path("html_url").asText("");

        if (commitBase == null) {
            // repo vazio: cria a branch
            Map<String, Object> refNova = Map.of(
                    "ref", "refs/heads/" + branch,
                    "sha", commitSha);
            post(token, "/repos/" + owner + "/" + repo + "/git/refs", refNova);
        } else {
            Map<String, Object> refAtualizada = Map.of(
                    "sha", commitSha,
                    "force", false);
            atualizarRef(token, owner, repo, branch, refAtualizada);
        }

        return new ResultadoPush(commitSha, urlCommit, arquivos.size());
    }

    /** Lista os caminhos de todos os arquivos .java do repositório. */
    public List<String> listarArquivosJava(String token, String owner, String repo, String branch) {
        JsonNode arvore = get(token, "/repos/" + owner + "/" + repo + "/git/trees/" + branch + "?recursive=1");
        List<String> caminhos = new ArrayList<>();

        for (JsonNode item : arvore.path("tree")) {
            if ("blob".equals(item.path("type").asText())
                    && item.path("path").asText().endsWith(".java")) {
                caminhos.add(item.path("path").asText());
            }
        }

        return caminhos;
    }

    /** Baixa o conteúdo de um arquivo (texto) do repositório. */
    public ArquivoRemoto baixarArquivo(String token, String owner, String repo, String branch, String caminho) {
        JsonNode resposta = get(token, "/repos/" + owner + "/" + repo + "/contents/"
                + caminho + "?ref=" + branch);

        String codificado = resposta.path("content").asText("");
        if (codificado.isBlank()) {
            throw new IllegalStateException("Arquivo vazio ou indisponível: " + caminho);
        }

        String conteudo = new String(
                Base64.getMimeDecoder().decode(codificado.replaceAll("\\s", "")),
                java.nio.charset.StandardCharsets.UTF_8);

        return new ArquivoRemoto(caminho, conteudo);
    }

    // --- primitivas HTTP ---

    private String obterRef(String token, String owner, String repo, String branch) {
        try {
            return get(token, "/repos/" + owner + "/" + repo + "/git/ref/heads/" + branch)
                    .path("object").path("sha").asText(null);
        } catch (GitHubErro e) {
            if (e.status == 404) return null; // repo recém-criado sem commits
            throw e;
        }
    }

    private void atualizarRef(String token, String owner, String repo, String branch, Object corpo) {
        String url = API + "/repos/" + owner + "/" + repo + "/git/refs/heads/" + branch;
        try {
            http.exchange(url, org.springframework.http.HttpMethod.PATCH,
                    entidade(token, corpo), JsonNode.class);
        } catch (org.springframework.web.client.HttpClientErrorException e) {
            throw new GitHubErro(e.getStatusCode().value(), e.getResponseBodyAsString(), e);
        } catch (org.springframework.web.client.RestClientException e) {
            throw new IllegalStateException("Falha de comunicação com o GitHub: " + e.getMessage(), e);
        }
    }

    private String criarBlob(String token, String owner, String repo, String conteudo) {
        return post(token, "/repos/" + owner + "/" + repo + "/git/blobs",
                Map.of("content", conteudo, "encoding", "utf-8"))
                .path("sha").asText();
    }

    private JsonNode get(String token, String caminho) {
        String url = caminho.startsWith("http") ? caminho : API + caminho;
        try {
            return http.exchange(url, org.springframework.http.HttpMethod.GET,
                    entidade(token, null), JsonNode.class).getBody();
        } catch (org.springframework.web.client.HttpClientErrorException e) {
            throw new GitHubErro(e.getStatusCode().value(), e.getResponseBodyAsString(), e);
        } catch (org.springframework.web.client.RestClientException e) {
            throw new IllegalStateException("Falha de comunicação com o GitHub: " + e.getMessage(), e);
        }
    }

    private JsonNode post(String token, String caminho, Object corpo) {
        String url = caminho.startsWith("http") ? caminho : API + caminho;
        try {
            return http.exchange(url, org.springframework.http.HttpMethod.POST,
                    entidade(token, corpo), JsonNode.class).getBody();
        } catch (org.springframework.web.client.HttpClientErrorException e) {
            throw new GitHubErro(e.getStatusCode().value(), e.getResponseBodyAsString(), e);
        } catch (org.springframework.web.client.RestClientException e) {
            throw new IllegalStateException("Falha de comunicação com o GitHub: " + e.getMessage(), e);
        }
    }

    private org.springframework.http.HttpEntity<Object> entidade(String token, Object corpo) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.set(HttpHeaders.ACCEPT, "application/vnd.github+json");
        headers.set("X-GitHub-Api-Version", "2022-11-28");
        headers.setContentType(MediaType.APPLICATION_JSON);
        return new org.springframework.http.HttpEntity<>(corpo, headers);
    }

    /** Erro HTTP conhecido da API do GitHub (mantém o status para decisões de fluxo). */
    public static class GitHubErro extends RuntimeException {
        public final int status;

        public GitHubErro(int status, String corpo, Throwable causa) {
            super("GitHub respondeu " + status + ": " + resumir(corpo), causa);
            this.status = status;
        }

        private static String resumir(String corpo) {
            try {
                return new com.fasterxml.jackson.databind.ObjectMapper()
                        .readTree(corpo)
                        .path("message")
                        .asText(corpo);
            } catch (Exception e) {
                return corpo;
            }
        }
    }
}
