package dao.jpa.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Vínculo entre um projeto do DiagramCode e um repositório no GitHub. */
@Entity
@Table(name = "projeto_github")
@Getter
@Setter
@NoArgsConstructor
public class ProjetoGitHubEntity {

    @Id
    @Column(name = "projeto_id", nullable = false, length = 64)
    private String projetoId;

    @Column(nullable = false, length = 391)
    private String repositorio; // owner/name

    @Column(name = "ultimo_commit_sha", length = 64)
    private String ultimoCommitSha;

    @Column(name = "sincronizado_em")
    private Instant sincronizadoEm;

    public ProjetoGitHubEntity(String projetoId, String repositorio) {
        this.projetoId = projetoId;
        this.repositorio = repositorio;
    }
}
