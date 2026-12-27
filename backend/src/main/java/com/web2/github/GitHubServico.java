package com.web2.github;

import com.web2.config.GitHubProperties;
import com.web2.metricas.MetricasNegocio;
import dao.ProjetoRepositorio;
import dao.jpa.GitHubConexaoJpaRepository;
import dao.jpa.ProjetoGitHubJpaRepository;
import dao.jpa.entity.GitHubConexaoEntity;
import dao.jpa.entity.ProjetoGitHubEntity;
import dto.GitHubPushResultado;
import dto.GitHubStatus;
import dto.GitHubSyncResultado;
import dto.GitHubVinculo;
import gerador.GeradorTemplate;
import gerador.ParserJavaUml;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import modelo.ArtefatoGerado;
import modelo.Projeto;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Regras da integração GitHub:
 *  - conectar/desconectar via OAuth (state anti-CSRF em memória, TTL 10 min);
 *  - push dos artefatos gerados (um commit único via Git Data API);
 *  - sincronização repo → UML (parse dos .java com JavaParser);
 *  - webhook re-parseia o repo quando alguém dá push no GitHub.
 */
@Service
public class GitHubServico {

    private static final Duration TTL_STATE = Duration.ofMinutes(10);
    private static final String BRANCH = "main";

    private final GitHubProperties props;
    private final GitHubApiClient api;
    private final GitHubConexaoJpaRepository conexoes;
    private final ProjetoGitHubJpaRepository vinculos;
    private final ProjetoRepositorio projetos;
    private final GeradorTemplate gerador;
    private final CriptografiaToken criptografia;
    private final MetricasNegocio metricas;

    /** state OAuth → (usuarioId, criadoEm). Em memória: state é de curta duração. */
    private final Map<String, EntradaState> statesPendentes = new ConcurrentHashMap<>();

    private record EntradaState(String usuarioId, Instant criadoEm) {}

    public GitHubServico(
            GitHubProperties props,
            GitHubApiClient api,
            GitHubConexaoJpaRepository conexoes,
            ProjetoGitHubJpaRepository vinculos,
            ProjetoRepositorio projetos,
            GeradorTemplate gerador,
            CriptografiaToken criptografia,
            MetricasNegocio metricas) {
        this.props = props;
        this.api = api;
        this.conexoes = conexoes;
        this.vinculos = vinculos;
        this.projetos = projetos;
        this.gerador = gerador;
        this.criptografia = criptografia;
        this.metricas = metricas;
    }

    // --- conexão OAuth ---

    public GitHubStatus status() {
        Optional<GitHubConexaoEntity> conexao = conexoes.findById(usuarioIdAtual());
        return new GitHubStatus(
                props.configurado(),
                conexao.isPresent(),
                conexao.map(GitHubConexaoEntity::getGithubLogin).orElse(null));
    }

    /** Gera a URL de autorização do GitHub e guarda o state para validar o callback. */
    public String urlAutorizacao() {
        if (!props.configurado()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Integração com GitHub não configurada no servidor (defina GITHUB_CLIENT_ID e GITHUB_CLIENT_SECRET)");
        }

        limparStatesExpirados();
        String state = UUID.randomUUID().toString();
        statesPendentes.put(state, new EntradaState(usuarioIdAtual(), Instant.now()));

        return "https://github.com/login/oauth/authorize"
                + "?client_id=" + props.clientId()
                + "&redirect_uri=" + props.redirectUri()
                + "&scope=repo"
                + "&state=" + state;
    }

    @Transactional
    public GitHubStatus conectar(String code, String state) {
        EntradaState entrada = statesPendentes.remove(state);

        if (entrada == null || Duration.between(entrada.criadoEm(), Instant.now()).compareTo(TTL_STATE) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "State de autorização inválido ou expirado. Tente conectar novamente.");
        }

        String token = api.trocarCodigoPorToken(
                props.clientId(), props.clientSecret(), code, props.redirectUri());

        if (token == null || token.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "GitHub não devolveu um token válido");
        }

        GitHubApiClient.GitHubUsuario usuario = api.buscarUsuarioAutenticado(token);

        GitHubConexaoEntity conexao = conexoes.findById(entrada.usuarioId())
                .orElseGet(() -> {
                    GitHubConexaoEntity nova = new GitHubConexaoEntity();
                    nova.setUsuarioId(entrada.usuarioId());
                    return nova;
                });

        conexao.setGithubLogin(usuario.login());
        conexao.setTokenCifrado(criptografia.cifrar(token));
        conexoes.save(conexao);

        return new GitHubStatus(true, true, usuario.login());
    }

    @Transactional
    public void desconectar() {
        conexoes.deleteById(usuarioIdAtual());
    }

    // --- repositórios ---

    /** Cria um repositório na conta do usuário conectado. */
    public String criarRepositorio(String nome, boolean privado) {
        String token = tokenAtual();
        return api.criarRepositorio(token, nome, privado, "Gerado pelo DiagramCode");
    }

    public GitHubVinculo vinculo(Projeto projeto) {
        validarDono(projeto);
        return vinculos.findById(projeto.getId())
                .map(v -> new GitHubVinculo(v.getRepositorio(), v.getUltimoCommitSha(), v.getSincronizadoEm()))
                .orElse(GitHubVinculo.semVinculo());
    }

    // --- push (DiagramCode → GitHub) ---

    @Transactional
    public GitHubPushResultado push(Projeto projeto, String nomeRepo, boolean privado) {
        try {
            validarDono(projeto);

            String token = tokenAtual();
            String login = conexoes.findById(usuarioIdAtual())
                    .map(GitHubConexaoEntity::getGithubLogin)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                            "Conta GitHub não conectada"));

            ProjetoGitHubEntity vinculo = vinculos.findById(projeto.getId()).orElse(null);
            String repo = resolverRepositorio(token, login, nomeRepo, privado, vinculo, projeto.getNome());

            // caminhos espelham a estrutura do código gerado (src/main/java/...)
            List<GitHubApiClient.ArquivoCommit> arquivos = new ArrayList<>();
            for (ArtefatoGerado artefato : gerador.gerarArtefatos(projeto)) {
                arquivos.add(new GitHubApiClient.ArquivoCommit(
                        caminhoDoArtefato(artefato), artefato.getConteudo()));
            }

            GitHubApiClient.ResultadoPush resultado = api.pushArquivos(
                    token, login, repo, BRANCH, arquivos,
                    "feat: gera projeto a partir do diagrama UML (DiagramCode)");

            ProjetoGitHubEntity salvo = vinculo != null ? vinculo : new ProjetoGitHubEntity(projeto.getId(), repo);
            salvo.setRepositorio(repo);
            salvo.setUltimoCommitSha(resultado.commitSha());
            salvo.setSincronizadoEm(Instant.now());
            vinculos.save(salvo);

            metricas.registrarGithubPushSucesso();
            return new GitHubPushResultado(
                    login + "/" + repo,
                    "https://github.com/" + login + "/" + repo,
                    resultado.urlCommit(),
                    resultado.commitSha(),
                    resultado.arquivos());
        } catch (RuntimeException e) {
            metricas.registrarGithubPushFalha();
            throw e;
        }
    }

    @Transactional
    public void desvincular(Projeto projeto) {
        validarDono(projeto);
        vinculos.deleteById(projeto.getId());
    }

    // --- sync (GitHub → DiagramCode) ---

    @Transactional
    public GitHubSyncResultado sincronizar(Projeto projeto) {
        try {
            validarDono(projeto);

            ProjetoGitHubEntity vinculo = vinculos.findById(projeto.getId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                            "Projeto não está vinculado a um repositório. Publique primeiro."));

            GitHubConexaoEntity conexao = conexoes.findById(projeto.getUsuarioId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                            "Conta GitHub do dono do projeto não está mais conectada"));

            String[] partes = dividirRepo(vinculo.getRepositorio());
            String token = criptografia.decifrar(conexao.getTokenCifrado());

            List<String> caminhos = api.listarArquivosJava(token, partes[0], partes[1], BRANCH);
            List<GitHubApiClient.ArquivoRemoto> remotos = new ArrayList<>();
            for (String caminho : caminhos) {
                remotos.add(api.baixarArquivo(token, partes[0], partes[1], BRANCH, caminho));
            }

            ParserJavaUml.ResultadoParse resultado = ParserJavaUml.parsear(ParserJavaUml.deRemotos(remotos));

            if (resultado.classes().isEmpty()) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "Nenhuma classe Java válida encontrada no repositório");
            }

            projeto.getClasses().clear();
            projeto.getClasses().addAll(resultado.classes());
            projeto.getRelacoes().clear();
            projeto.getRelacoes().addAll(resultado.relacoes());
            projetos.salvar(projeto);

            vinculo.setSincronizadoEm(Instant.now());
            vinculos.save(vinculo);

            metricas.registrarGithubSyncSucesso();
            return new GitHubSyncResultado(
                    vinculo.getRepositorio(),
                    remotos.size(),
                    resultado.arquivosIgnorados(),
                    resultado.classes().size(),
                    resultado.classes().stream().mapToInt(c -> c.atributosSeguro().size()).sum(),
                    resultado.classes().stream().mapToInt(c -> c.metodosSeguro().size()).sum(),
                    resultado.relacoes().size());
        } catch (RuntimeException e) {
            metricas.registrarGithubSyncFalha();
            throw e;
        }
    }

    // --- webhook ---

    /**
     * Re-sincroniza os projetos vinculados ao repositório que recebeu um push.
     * Retorna quantos projetos foram atualizados (0 é resposta válida).
     */
    @Transactional
    public int sincronizarPorWebhook(String repositorioFullName) {
        List<ProjetoGitHubEntity> alvo = vinculos.findAllByRepositorio(repositorioFullName);
        int atualizados = 0;

        for (ProjetoGitHubEntity vinculo : alvo) {
            Optional<Projeto> projeto = projetos.buscarPorId(vinculo.getProjetoId());
            if (projeto.isEmpty()) {
                continue;
            }
            sincronizarWebhookInterno(projeto.get(), vinculo);
            atualizados++;
        }

        return atualizados;
    }

    private void sincronizarWebhookInterno(Projeto projeto, ProjetoGitHubEntity vinculo) {
        GitHubConexaoEntity conexao = conexoes.findById(projeto.getUsuarioId()).orElse(null);
        if (conexao == null) {
            return;
        }

        String[] partes = dividirRepo(vinculo.getRepositorio());
        String token = criptografia.decifrar(conexao.getTokenCifrado());

        List<String> caminhos = api.listarArquivosJava(token, partes[0], partes[1], BRANCH);
        List<GitHubApiClient.ArquivoRemoto> remotos = new ArrayList<>();
        for (String caminho : caminhos) {
            remotos.add(api.baixarArquivo(token, partes[0], partes[1], BRANCH, caminho));
        }

        ParserJavaUml.ResultadoParse resultado = ParserJavaUml.parsear(ParserJavaUml.deRemotos(remotos));
        if (resultado.classes().isEmpty()) {
            return;
        }

        projeto.getClasses().clear();
        projeto.getClasses().addAll(resultado.classes());
        projeto.getRelacoes().clear();
        projeto.getRelacoes().addAll(resultado.relacoes());
        projetos.salvar(projeto);

        vinculo.setSincronizadoEm(Instant.now());
        vinculos.save(vinculo);
    }

    // --- auxiliares ---

    private String resolverRepositorio(
            String token, String login, String nomeRepo, boolean privado,
            ProjetoGitHubEntity vinculo, String nomeProjeto) {

        if (vinculo != null) {
            // já vinculado: o repositório é o mesmo (ignora nome diferente no corpo)
            return vinculo.getRepositorio().contains("/")
                    ? vinculo.getRepositorio().substring(vinculo.getRepositorio().indexOf('/') + 1)
                    : vinculo.getRepositorio();
        }

        String nome = nomeRepo != null && !nomeRepo.isBlank()
                ? nomeRepo
                : slug(Objects.requireNonNullElse(nomeProjeto, "projeto-diagramcode"));

        if (api.repositorioExiste(token, login, nome)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Já existe um repositório chamado '" + nome + "' na sua conta. Use outro nome.");
        }

        api.criarRepositorio(token, nome, privado, "Gerado pelo DiagramCode");
        return nome;
    }

    private static String slug(String nome) {
        String slug = nome.toLowerCase()
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        return slug.isBlank() ? "projeto-diagramcode" : slug;
    }

    /** Caminho do arquivo no repo, espelhando a estrutura do projeto Spring Boot gerado. */
    private static String caminhoDoArtefato(ArtefatoGerado artefato) {
        String nome = artefato.getNome();
        String tipo = artefato.getTipo() == null ? "" : artefato.getTipo();

        if (nome.endsWith(".java") && !"CONFIG".equals(tipo)) {
            return "src/main/java/com/example/demo/model/" + nome;
        }
        if ("Application.java".equals(nome)) {
            return "src/main/java/com/example/demo/Application.java";
        }
        if (nome.endsWith(".java")) {
            return "src/main/java/com/example/demo/" + nome;
        }
        if (nome.equals("main.tf") || nome.equals("deployment.yaml")) {
            return "infra/" + nome;
        }
        if (nome.equals("diagrama.mmd") || nome.equals("cloud.mmd")) {
            return "docs/diagramas/" + nome;
        }
        return nome; // pom.xml, application.yml na raiz
    }

    private static String[] dividirRepo(String fullName) {
        String[] partes = fullName.split("/");
        if (partes.length != 2) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Repositório vinculado inválido: " + fullName);
        }
        return partes;
    }

    private String tokenAtual() {
        return conexoes.findById(usuarioIdAtual())
                .map(GitHubConexaoEntity::getTokenCifrado)
                .map(criptografia::decifrar)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                        "Conta GitHub não conectada"));
    }

    private void validarDono(Projeto projeto) {
        String usuarioId = usuarioIdAtual();
        if (!Objects.equals(projeto.getUsuarioId(), usuarioId)) {
            throw new AccessDeniedException("Você não possui acesso a este projeto");
        }
    }

    private static String usuarioIdAtual() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        Object principal = authentication == null ? null : authentication.getPrincipal();

        if (principal instanceof modelo.Usuario usuario
                && usuario.getId() != null
                && !usuario.getId().isBlank()) {
            return usuario.getId();
        }

        throw new AccessDeniedException("Usuário não autenticado");
    }

    private void limparStatesExpirados() {
        Instant limite = Instant.now().minus(TTL_STATE);
        statesPendentes.entrySet().removeIf(e -> e.getValue().criadoEm().isBefore(limite));
    }

    /** Verificação HMAC-SHA256 do webhook (X-Hub-Signature-256). */
    public static boolean assinaturaValida(String corpo, String assinaturaHeader, String segredo) {
        if (segredo == null || segredo.isBlank() || assinaturaHeader == null
                || !assinaturaHeader.startsWith("sha256=")) {
            return false;
        }

        try {
            javax.crypto.spec.SecretKeySpec chave = new javax.crypto.spec.SecretKeySpec(
                    segredo.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(chave);
            byte[] calculado = mac.doFinal(corpo.getBytes(StandardCharsets.UTF_8));
            String esperado = "sha256=" + HexFormat.of().formatHex(calculado);
            return MessageDigest.isEqual(
                    esperado.getBytes(StandardCharsets.UTF_8),
                    assinaturaHeader.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException | java.security.InvalidKeyException e) {
            return false;
        }
    }
}
