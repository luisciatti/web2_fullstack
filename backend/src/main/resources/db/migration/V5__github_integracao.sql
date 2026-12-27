-- Integração com GitHub: token OAuth por usuário e vínculo projeto ↔ repositório.

CREATE TABLE github_conexao (
    usuario_id VARCHAR(64) NOT NULL,
    github_login VARCHAR(150) NOT NULL,
    token_cifrado TEXT NOT NULL,
    criado_em TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    atualizado_em TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (usuario_id),
    CONSTRAINT fk_github_conexao_usuario FOREIGN KEY (usuario_id) REFERENCES usuario(id) ON DELETE CASCADE
);

CREATE TABLE projeto_github (
    projeto_id VARCHAR(64) NOT NULL,
    repositorio VARCHAR(391) NOT NULL, -- owner/name (máximo do GitHub: 39 + 1 + 100)
    ultimo_commit_sha VARCHAR(64),
    sincronizado_em TIMESTAMP,
    PRIMARY KEY (projeto_id),
    CONSTRAINT fk_projeto_github_projeto FOREIGN KEY (projeto_id) REFERENCES projeto(id) ON DELETE CASCADE
);
