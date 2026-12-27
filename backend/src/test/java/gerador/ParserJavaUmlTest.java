package gerador;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class ParserJavaUmlTest {

    private static final String PEDIDO = """
            package com.example.demo.model;

            import java.util.List;

            @Entity
            public class Pedido {
                private Long id;
                private String numero;
                private List<ItemPedido> itens;
                private Cliente cliente;

                public String getNumero() {
                    return numero;
                }

                public void setNumero(String numero) {
                    this.numero = numero;
                }
            }
            """;

    private static final String CLIENTE = """
            package com.example.demo.model;

            public class Cliente {
                private Long id;
                private String nome;
                private static final String TIPO = "PF";

                public String getNome() {
                    return nome;
                }
            }
            """;

    private static final String ITEM = """
            package com.example.demo.model;

            public class ItemPedido {
                private Long id;
                private Integer quantidade;
            }
            """;

    @Test
    void converteClassesAtributosEMetodos() {
        ParserJavaUml.ResultadoParse resultado = ParserJavaUml.parsear(List.of(
                new ParserJavaUml.GitHubArquivo("src/main/java/com/example/demo/model/Pedido.java", PEDIDO),
                new ParserJavaUml.GitHubArquivo("src/main/java/com/example/demo/model/Cliente.java", CLIENTE),
                new ParserJavaUml.GitHubArquivo("src/main/java/com/example/demo/model/ItemPedido.java", ITEM)));

        assertEquals(3, resultado.arquivosParseados());
        assertEquals(0, resultado.arquivosIgnorados());
        assertEquals(3, resultado.classes().size());

        var pedido = resultado.classes().stream()
                .filter(c -> c.nome().equals("Pedido"))
                .findFirst()
                .orElseThrow();

        assertTrue(pedido.atributosSeguro().stream()
                .anyMatch(a -> a.nome().equals("numero") && a.tipo().equals("String")));
        assertTrue(pedido.atributosSeguro().stream()
                .anyMatch(a -> a.nome().equals("itens") && a.tipo().equals("List<ItemPedido>")));
        assertTrue(pedido.metodosSeguro().stream()
                .anyMatch(m -> m.nome().equals("getNumero") && m.tipoRetorno().equals("String")));
    }

    @Test
    void campoSimplesDeOutraClasseViraUmParaUm() {
        ParserJavaUml.ResultadoParse resultado = ParserJavaUml.parsear(List.of(
                new ParserJavaUml.GitHubArquivo("Pedido.java", PEDIDO),
                new ParserJavaUml.GitHubArquivo("Cliente.java", CLIENTE)));

        assertTrue(resultado.relacoes().stream()
                .anyMatch(r -> r.origem().equals("Pedido")
                        && r.destino().equals("Cliente")
                        && r.tipo().equals("ONE_TO_ONE")));
    }

    @Test
    void campoListaDeOutraClasseViraUmParaMuitos() {
        ParserJavaUml.ResultadoParse resultado = ParserJavaUml.parsear(List.of(
                new ParserJavaUml.GitHubArquivo("Pedido.java", PEDIDO),
                new ParserJavaUml.GitHubArquivo("ItemPedido.java", ITEM)));

        assertTrue(resultado.relacoes().stream()
                .anyMatch(r -> r.origem().equals("Pedido")
                        && r.destino().equals("ItemPedido")
                        && r.tipo().equals("ONE_TO_MANY")));
    }

    @Test
    void tiposDoJdkNaoGeramRelacoes() {
        ParserJavaUml.ResultadoParse resultado = ParserJavaUml.parsear(List.of(
                new ParserJavaUml.GitHubArquivo("Cliente.java", CLIENTE)));

        assertTrue(resultado.relacoes().isEmpty());
    }

    @Test
    void arquivoQuebradoNaoDerrubaOSync() {
        ParserJavaUml.ResultadoParse resultado = ParserJavaUml.parsear(List.of(
                new ParserJavaUml.GitHubArquivo("quebrado.java", "class Pedido {"),
                new ParserJavaUml.GitHubArquivo("Cliente.java", CLIENTE)));

        assertEquals(1, resultado.arquivosParseados());
        assertEquals(1, resultado.arquivosIgnorados());
        assertEquals(1, resultado.classes().size());
    }

    @Test
    void extraiNomeDaClasseDoCaminho() {
        assertEquals("Pedido", ParserJavaUml.nomeClasseDoCaminho("src/main/java/com/example/demo/model/Pedido.java"));
        assertEquals("Pedido", ParserJavaUml.nomeClasseDoCaminho("Pedido.java"));
    }
}
