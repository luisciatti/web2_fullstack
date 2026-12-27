package dto;

/** Resultado do push dos artefatos gerados para o GitHub. */
public record GitHubPushResultado(
        String repositorio, // owner/name
        String url, // html_url do repositório
        String urlCommit,
        String commitSha,
        int arquivos) {
}
