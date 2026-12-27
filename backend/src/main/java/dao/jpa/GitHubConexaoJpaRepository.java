package dao.jpa;

import dao.jpa.entity.GitHubConexaoEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GitHubConexaoJpaRepository extends JpaRepository<GitHubConexaoEntity, String> {}
