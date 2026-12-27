package dao.jpa;

import dao.jpa.entity.ProjetoGitHubEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProjetoGitHubJpaRepository extends JpaRepository<ProjetoGitHubEntity, String> {

    Optional<ProjetoGitHubEntity> findByRepositorio(String repositorio);

    List<ProjetoGitHubEntity> findAllByRepositorio(String repositorio);

    List<ProjetoGitHubEntity> findByRepositorioIn(List<String> repositorios);
}
