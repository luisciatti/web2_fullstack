package dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Corpo do push para o GitHub. O campo repo é opcional: se vazio, usa o
 * repositório já vinculado ao projeto ou cria um com o nome do projeto.
 */
public record GitHubPushRequest(
        @Size(max = 100)
        @Pattern(regexp = "^[A-Za-z0-9_.-]*$", message = "Use apenas letras, números, ponto, hífen ou underline")
        String repo,
        boolean privado) {
}
