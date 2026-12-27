package com.web2.github;

import dto.GitHubConectarRequest;
import dto.GitHubPushRequest;
import dto.GitHubPushResultado;
import dto.GitHubStatus;
import dto.GitHubSyncResultado;
import dto.GitHubVinculo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Map;
import modelo.Projeto;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import servico.ProjetoServico;

/**
 * Endpoints da integração GitHub:
 *  - /api/github/** → conexão OAuth e criação de repositório;
 *  - /api/projetos/{id}/github/** → vínculo, push e sync por projeto.
 */
@RestController
@CrossOrigin(origins = { "http://localhost:5173", "http://localhost:5174" })
@Tag(name = "GitHub", description = "Conexão OAuth, publicação dos artefatos e sincronização repo → UML")
public class GitHubControlador {

    private final GitHubServico servico;
    private final ProjetoServico projetoServico;

    public GitHubControlador(GitHubServico servico, ProjetoServico projetoServico) {
        this.servico = servico;
        this.projetoServico = projetoServico;
    }

    // --- conexão ---

    @GetMapping("/api/github/status")
    @Operation(summary = "Estado da conexão GitHub do usuário logado")
    public GitHubStatus status() {
        return servico.status();
    }

    @GetMapping("/api/github/autorizar")
    @Operation(summary = "URL de autorização OAuth do GitHub (redirecione o navegador para ela)")
    public Map<String, String> autorizar() {
        return Map.of("url", servico.urlAutorizacao());
    }

    @PostMapping("/api/github/conectar")
    @Operation(summary = "Troca o código do callback OAuth pelo token e salva a conexão")
    public GitHubStatus conectar(@Valid @RequestBody GitHubConectarRequest requisicao) {
        return servico.conectar(requisicao.code(), requisicao.state());
    }

    @DeleteMapping("/api/github/conectar")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Desconecta a conta GitHub do usuário")
    public void desconectar() {
        servico.desconectar();
    }

    @PostMapping("/api/github/repos")
    @Operation(summary = "Cria um repositório na conta GitHub conectada")
    public Map<String, String> criarRepositorio(@RequestBody Map<String, Object> corpo) {
        String nome = String.valueOf(corpo.getOrDefault("nome", "")).trim();
        boolean privado = Boolean.parseBoolean(String.valueOf(corpo.getOrDefault("privado", "false")));

        if (nome.isBlank() || !nome.matches("^[A-Za-z0-9_.-]{1,100}$")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nome de repositório inválido");
        }

        return Map.of("repositorio", servico.criarRepositorio(nome, privado));
    }

    // --- por projeto ---

    @GetMapping("/api/projetos/{id}/github")
    @Operation(summary = "Vínculo do projeto com o repositório GitHub")
    public GitHubVinculo vinculo(@PathVariable String id) {
        return servico.vinculo(projeto(id));
    }

    @PostMapping("/api/projetos/{id}/github/push")
    @Operation(summary = "Gera os artefatos do projeto e comita no GitHub (um único commit)")
    public GitHubPushResultado push(@PathVariable String id, @Valid @RequestBody(required = false) GitHubPushRequest requisicao) {
        GitHubPushRequest pedido = requisicao == null
                ? new GitHubPushRequest(null, false)
                : requisicao;
        return servico.push(projeto(id), pedido.repo(), pedido.privado());
    }

    @PostMapping("/api/projetos/{id}/github/sync")
    @Operation(summary = "Baixa os .java do repositório e atualiza a UML do projeto")
    public GitHubSyncResultado sincronizar(@PathVariable String id) {
        return servico.sincronizar(projeto(id));
    }

    @DeleteMapping("/api/projetos/{id}/github")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Remove o vínculo do projeto com o repositório")
    public void desvincular(@PathVariable String id) {
        servico.desvincular(projeto(id));
    }

    private Projeto projeto(String id) {
        return projetoServico.buscarPorId(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Projeto não encontrado: " + id));
    }
}
