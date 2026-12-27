package dto;

import java.time.Instant;

/** Vínculo de um projeto com o repositório GitHub. */
public record GitHubVinculo(
        String repositorio, // null quando o projeto não está vinculado
        String ultimoCommitSha,
        Instant sincronizadoEm) {

    public static GitHubVinculo semVinculo() {
        return new GitHubVinculo(null, null, null);
    }
}
