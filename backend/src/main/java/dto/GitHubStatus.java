package dto;

/** Estado da conexão GitHub do usuário autenticado. */
public record GitHubStatus(
        boolean configurado, // servidor tem GITHUB_CLIENT_ID/SECRET
        boolean conectado, // usuário tem token salvo
        String login) {
}
