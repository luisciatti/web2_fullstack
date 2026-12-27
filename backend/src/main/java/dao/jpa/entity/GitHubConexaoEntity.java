package dao.jpa.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Conexão GitHub de um usuário: login e token OAuth cifrado (AES-GCM).
 * O token nunca volta para o frontend — só o login é exposto.
 */
@Entity
@Table(name = "github_conexao")
@Getter
@Setter
@NoArgsConstructor
public class GitHubConexaoEntity {

    @Id
    @Column(name = "usuario_id", nullable = false, length = 64)
    private String usuarioId;

    @Column(name = "github_login", nullable = false, length = 150)
    private String githubLogin;

    @Column(name = "token_cifrado", nullable = false, columnDefinition = "TEXT")
    private String tokenCifrado;
}
