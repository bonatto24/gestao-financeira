package com.gestaofinanceira.mercado.dominio;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

class NomesTest {

    @Test
    void chaveIgnoraAcentoCaixaPluralESinonimos() {
        assertEquals(Nomes.chave("Mussarela fatiada"), Nomes.chave("MUCARELA FATIADA"));
        assertEquals(Nomes.chave("Cenoura"), Nomes.chave("cenora"));
        assertEquals(Nomes.chave("Refrigerante cola"), Nomes.chave("refri cola"));
        assertEquals(Nomes.chave("Ovos"), Nomes.chave("ovo"));
    }

    @Test
    void extraiTamanhoEPrecoDoNome() {
        var e = Nomes.extrairTamanho("Nata (200g)");
        assertEquals("Nata", e.nome());
        assertEquals("200 g", e.tamanho());
        var l = Nomes.extrairTamanho("Leite 1,5L");
        assertEquals("1,5 L", l.tamanho());
        assertEquals("Carne", Nomes.extrairTamanho("Carne (35,90 KG)").nome());
    }

    @Test
    void ratioIgualAoDoPython() {
        // difflib.SequenceMatcher(None, "abcd", "bcde").ratio() == 0.75
        assertEquals(0.75, Nomes.ratio("abcd", "bcde"), 1e-9);
        assertEquals(1.0, Nomes.ratio("abc", "abc"), 1e-9);
        assertEquals(0.0, Nomes.ratio("abc", "xyz"), 1e-9);
        assertEquals(0.8, Nomes.ratio("abcde", "abcdx"), 1e-9);
    }

    @Test
    void identificaProdutoExistentePorApelidoOuChave() {
        var produtos = List.of(new Nomes.Produto(1, "Leite integral"), new Nomes.Produto(2, "Mussarela fatiada"));
        var apelidos = List.of(new Nomes.Apelido("LEITE INT TIROL 1L", 1, "Tirol", "1 L"));
        var r1 = Nomes.identificar("leite int tirol 1l", produtos, apelidos);
        assertEquals(Long.valueOf(1L), r1.produtoId());
        assertEquals("Tirol", r1.marca());
        var r2 = Nomes.identificar("MUCARELA FATIADA", produtos, apelidos);
        assertEquals(Long.valueOf(2L), r2.produtoId());
    }

    @Test
    void naoChutaProdutoDiferenteEOferecesSugestoes() {
        var produtos = List.of(new Nomes.Produto(1, "Leite integral"), new Nomes.Produto(2, "Leite condensado"));
        var r = Nomes.identificar("leite desnatado", produtos, List.of());
        assertTrue(r.produtoId() == null);
        assertFalse(r.sugestoes().isEmpty());
        var vazio = Nomes.identificar("   ", produtos, List.of());
        assertTrue(vazio.produtoId() == null);
        assertTrue(vazio.sugestoes().isEmpty());
    }

    @Test
    void semelhancaPenalizaPalavraQueMudaOProduto() {
        double com = Nomes.semelhanca(Nomes.chave("Leite integral"), Nomes.chave("Leite desnatado"));
        double igual = Nomes.semelhanca(Nomes.chave("Leite integral"), Nomes.chave("Leite integral"));
        assertEquals(1.0, igual, 1e-9);
        assertTrue(com < 0.9);
    }
}
