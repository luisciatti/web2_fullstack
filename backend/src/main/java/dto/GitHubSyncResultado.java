package dto;

/** Resultado da sincronização repo → UML (parse dos .java do repositório). */
public record GitHubSyncResultado(
        String repositorio,
        int arquivosJava,
        int arquivosIgnorados,
        int classes,
        int atributos,
        int metodos,
        int relacoes) {
}
