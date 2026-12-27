package gerador;

import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import modelo.AtributoDef;
import modelo.ClasseDef;
import modelo.MetodoDef;
import modelo.RelacaoDef;

/**
 * Converte código Java de volta para o modelo UML (ClasseDef/AtributoDef/
 * MetodoDef/RelacaoDef) — o caminho "repo → diagrama" da sincronização.
 *
 * Regras de conversão:
 *  - Cada classe top-level vira uma ClasseDef (interfaces e enums são ignorados).
 *  - Campos de instância viram AtributoDef; o campo "id" gerado pelo exportador é mantido
 *    (reflete o código real), getters/setters viram métodos normalmente.
 *  - Campo do tipo "OutraClasse" → relação ONE_TO_ONE.
 *  - Campo do tipo "List<OutraClasse>" / "Set<...>" / "Collection<...>" → ONE_TO_MANY.
 *  - Herança (extends/implements) não é representada: o editor só tem os quatro
 *    tipos de cardinalidade, então heranças são ignoradas.
 */
public final class ParserJavaUml {

    private static final Pattern TIPO_COLECAO = Pattern.compile(
            "^(List|Set|Collection|Iterable)<\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*>$");

    /** Declaração intermediária de uma classe extraída dos fontes. */
    private record Declaracao(
            String nome,
            List<AtributoDef> atributos,
            List<MetodoDef> metodos,
            List<String> referenciasUm,
            List<String> referenciasMuitos) {}

    private ParserJavaUml() {
    }

    public record ResultadoParse(
            List<ClasseDef> classes,
            List<RelacaoDef> relacoes,
            int arquivosParseados,
            int arquivosIgnorados) {}

    /** Parseia uma lista de arquivos .java (caminho + conteúdo). */
    public static ResultadoParse parsear(List<GitHubArquivo> arquivos) {
        List<Declaracao> declaracoes = new ArrayList<>();
        int ignorados = 0;

        for (GitHubArquivo arquivo : arquivos) {
            try {
                CompilationUnit unidade = StaticJavaParser.parse(arquivo.conteudo());
                for (ClassOrInterfaceDeclaration tipo : unidade.findAll(ClassOrInterfaceDeclaration.class)) {
                    if (!tipo.isTopLevelType()) {
                        continue;
                    }
                    declaracoes.add(declaracaoDe(tipo));
                }
            } catch (Exception e) {
                // Arquivo que não compila ou não é uma classe: não derruba a sincronização.
                ignorados++;
            }
        }

        Set<String> nomesClasses = new LinkedHashSet<>();
        declaracoes.forEach(d -> nomesClasses.add(d.nome()));

        List<ClasseDef> classes = new ArrayList<>();
        List<RelacaoDef> relacoes = new ArrayList<>();
        Set<String> relacoesVistas = new LinkedHashSet<>();

        for (Declaracao d : declaracoes) {
            classes.add(new ClasseDef(d.nome(), d.atributos(), d.metodos()));

            for (String destino : d.referenciasUm()) {
                if (nomesClasses.contains(destino)) {
                    adicionarRelacao(relacoes, relacoesVistas, d.nome(), destino, "ONE_TO_ONE");
                }
            }
            for (String destino : d.referenciasMuitos()) {
                if (nomesClasses.contains(destino)) {
                    adicionarRelacao(relacoes, relacoesVistas, d.nome(), destino, "ONE_TO_MANY");
                }
            }
        }

        return new ResultadoParse(classes, relacoes, declaracoes.size(), ignorados);
    }

    /** Caminho do arquivo Java gerado pelo exportador → nome da classe. */
    public static String nomeClasseDoCaminho(String caminho) {
        String nome = caminho;
        int barra = nome.lastIndexOf('/');
        if (barra >= 0) {
            nome = nome.substring(barra + 1);
        }
        return nome.endsWith(".java") ? nome.substring(0, nome.length() - 5) : nome;
    }

    private static Declaracao declaracaoDe(ClassOrInterfaceDeclaration tipo) {
        List<AtributoDef> atributos = new ArrayList<>();
        List<MetodoDef> metodos = new ArrayList<>();
        List<String> referenciasUm = new ArrayList<>();
        List<String> referenciasMuitos = new ArrayList<>();

        for (FieldDeclaration campo : tipo.getFields()) {
            if (campo.isStatic()) {
                continue;
            }

            String textoTipo = campo.getElementType().asString();
            String nomeCampo = campo.getVariable(0).getNameAsString();

            atributos.add(new AtributoDef(nomeCampo, simplificar(textoTipo)));

            Matcher colecao = TIPO_COLECAO.matcher(textoTipo);
            if (colecao.matches()) {
                referenciasMuitos.add(colecao.group(2));
            } else if (ehTipoSimples(textoTipo)) {
                referenciasUm.add(textoTipo);
            }
        }

        for (MethodDeclaration metodo : tipo.getMethods()) {
            if (metodo.isStatic()) {
                continue;
            }
            metodos.add(new MetodoDef(
                    metodo.getNameAsString(),
                    simplificar(metodo.getType().asString())));
        }

        return new Declaracao(tipo.getNameAsString(), atributos, metodos, referenciasUm, referenciasMuitos);
    }

    private static void adicionarRelacao(
            List<RelacaoDef> relacoes, Set<String> vistas,
            String origem, String destino, String tipoCardinalidade) {

        if (origem.equals(destino)) {
            return;
        }

        String chave = origem + "->" + destino + ":" + tipoCardinalidade;
        if (!vistas.add(chave)) {
            return;
        }

        relacoes.add(new RelacaoDef(origem, destino, tipoCardinalidade));
    }

    /** Tipos que apontam para outra classe do projeto (não primitivos/wrappers). */
    private static boolean ehTipoSimples(String tipo) {
        String base = tipo.contains("<") ? tipo.substring(0, tipo.indexOf('<')) : tipo;
        return Character.isUpperCase(base.charAt(0))
                && !tipo.equals("String")
                && !base.matches("Long|Integer|Double|Float|Boolean|BigDecimal|LocalDate|LocalDateTime|Object");
    }

    /** Remove generics de tipos que o editor não representa (ex.: Map<String, X>). */
    private static String simplificar(String tipo) {
        if (tipo.matches("(List|Set|Collection|Iterable)<.*>")) {
            String interno = tipo.substring(tipo.indexOf('<') + 1, tipo.lastIndexOf('>')).trim();
            return "List<" + simplificar(interno) + ">";
        }
        return tipo.replaceAll("<.*>", "").trim();
    }

    /** Entrada simples de arquivo (evita depender do client HTTP no teste unitário). */
    public record GitHubArquivo(String caminho, String conteudo) {}

    /** Converte os arquivos remotos do client para a entrada do parser. */
    public static List<GitHubArquivo> deRemotos(List<com.web2.github.GitHubApiClient.ArquivoRemoto> remotos) {
        List<GitHubArquivo> lista = new ArrayList<>();
        for (com.web2.github.GitHubApiClient.ArquivoRemoto remoto : remotos) {
            lista.add(new GitHubArquivo(remoto.caminho(), remoto.conteudo()));
        }
        return lista;
    }
}
