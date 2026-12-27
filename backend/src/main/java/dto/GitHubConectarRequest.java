package dto;

import jakarta.validation.constraints.NotBlank;

/** Código e state devolvidos pelo GitHub no callback do OAuth. */
public record GitHubConectarRequest(
        @NotBlank String code,
        @NotBlank String state) {
}
