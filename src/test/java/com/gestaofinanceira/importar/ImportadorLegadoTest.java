package com.gestaofinanceira.importar;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gestaofinanceira.TestesSuporte;
import com.gestaofinanceira.api.ErroApi;
import com.gestaofinanceira.conta.Usuario;
import com.gestaofinanceira.fin.Db;
import com.gestaofinanceira.mercado.MercadoService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Importa um backup (formato da versão Python, dados sintéticos) para uma conta nova: tabelas com chave composta, referências e mercado da casa. */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestesSuporte.class)
class ImportadorLegadoTest {

    @Autowired ImportadorLegado importador;
    @Autowired TestesSuporte suporte;
    @Autowired Db db;
    @Autowired ObjectMapper json;
    @Autowired MercadoService mercado;
    @Autowired TransactionTemplate tx;

    private static final String BACKUP = """
            {"formato":"gestao-financeira-backup","versao":1,"tabelas":{
              "pessoas":[{"id":1,"nome":"Ana","cor":"#2744d8"},{"id":2,"nome":"Bia","cor":"#c2417c"}],
              "config":[{"pessoa_id":1,"pct_necessidades":50,"pct_desejos":20,"pct_poupanca":30,"renda_planejada":5000,"limite_verde":80}],
              "categorias":[{"id":10,"pessoa_id":1,"emoji":"🛒","nome":"Mercado","descricao":"","ordem":1,"ativa":1,"itens":1},
                            {"id":11,"pessoa_id":2,"emoji":"🛒","nome":"Mercado","descricao":"","ordem":1,"ativa":1,"itens":1},
                            {"id":12,"pessoa_id":1,"emoji":"💊","nome":"Saúde","descricao":"","ordem":2,"ativa":1,"itens":0}],
              "cartoes":[{"id":20,"pessoa_id":1,"nome":"Cartão A","banco":"Banco","limite":3000,"dia_fechamento":10,"cor":"#2744d8","ordem":1,"ativo":1}],
              "fixas":[{"id":30,"pessoa_id":1,"descricao":"Aluguel","dia":5,"tipo":"Necessidades","valor":1200,"categoria_id":10,"forma":"pix","cartao_id":null,"observacao":"","inicio":"2026-01","fim":null,"ordem":1}],
              "meses":[{"pessoa_id":1,"ano":2026,"mes":12,"renda_planejada":5200},{"pessoa_id":2,"ano":2026,"mes":12,"renda_planejada":null}],
              "metas":[{"id":40,"pessoa_id":1,"nome":"Viagem","valor_total":3000,"valor_inicial":0,"cor":"#0b8f8f","ordem":1,"ativa":1}],
              "lancamentos":[
                {"id":50,"pessoa_id":1,"ano":2026,"mes":12,"dia":2,"descricao":"Mercado Alfa","tipo":"Necessidades","valor":150.5,"categoria_id":10,"forma":"cartao","cartao_id":20,"pago":1,"observacao":"","fixa_id":null,"editado":0,"meta_id":null},
                {"id":51,"pessoa_id":2,"ano":2026,"mes":12,"dia":3,"descricao":"Mercado Beta","tipo":"Necessidades","valor":80,"categoria_id":11,"forma":"pix","cartao_id":null,"pago":1,"observacao":"","fixa_id":null,"editado":0,"meta_id":null}],
              "parcelamentos":[{"id":60,"pessoa_id":1,"descricao":"Notebook","cartao_id":20,"dia":10,"valor_total":3000,"parcelas":10,"valor_parcela":300,"inicio":"2026-06","categoria_id":12,"observacao":""}],
              "objetivos_ano":[],
              "patrimonio":[{"id":70,"pessoa_id":1,"secao":"guardado","nome":"Reserva","valor":1000,"atualizado_em":"2026-12-01","dados":"{\\"banco\\":\\"X\\"}","ordem":1}],
              "invest_ativos":[{"id":99,"pessoa_id":1,"ticker":"PETR4","quantidade":100}],
              "mercado_config":[{"pessoa_id":1,"orcamento":900},{"pessoa_id":2,"orcamento":0}],
              "mercado_categorias":[{"id":80,"pessoa_id":1,"nome":"Saúde","emoji":"💊","ordem":1,"categoria_id":12},{"id":81,"pessoa_id":2,"nome":"Saúde","emoji":"💊","ordem":1,"categoria_id":null}],
              "mercado_produtos":[{"id":90,"pessoa_id":1,"nome":"Leite integral","categoria":"Mercearia","unidade":"L"},
                                  {"id":91,"pessoa_id":2,"nome":"leite integral","categoria":"Mercearia","unidade":"L"}],
              "mercado_apelidos":[{"id":100,"pessoa_id":1,"produto_id":90,"chave":"leite int","nome":"Leite integral","marca":"Marca","tamanho":"1 L"}],
              "mercado_itens":[
                {"id":110,"pessoa_id":1,"produto_id":90,"lancamento_id":50,"data":"2026-12-02","loja":"Alfa","nome_original":"LEITE INT 1L","qtd":6,"unidade":"L","valor":30,"marca":"","tamanho":"","obs":"","origem":"app"},
                {"id":111,"pessoa_id":2,"produto_id":91,"lancamento_id":51,"data":"2026-12-03","loja":"Beta","nome_original":"Leite integral","qtd":2,"unidade":"L","valor":12,"marca":"","tamanho":"","obs":"","origem":"app"}],
              "mercado_lista":[{"pessoa_id":1,"produto_id":90,"incluir":1,"qtd":4,"estoque":null}]
            }}
            """;

    private long novaConta() {
        Usuario u = suporte.contaGratis();
        // a conta nasce com uma pessoa; o importador espera uma conta vazia (como a do administrador na primeira subida)
        db.exec("DELETE FROM pessoas WHERE conta_id=?", u.getId());
        return u.getId();
    }

    @Test
    void importaPessoasConfigMesesLancamentosEReferencias() throws Exception {
        long conta = novaConta();
        JsonNode raiz = json.readTree(BACKUP);
        Map<String, Object> resumo = tx.execute(st -> importador.importar(conta, raiz));
        assertEquals(2, resumo.get("pessoas"));
        assertEquals(2, resumo.get("lancamentos"));
        assertEquals(2L, db.count("SELECT COUNT(*) FROM pessoas WHERE conta_id=?", conta));
        // as duas pessoas têm configuração, mesmo a que não veio no arquivo
        assertEquals(2L, db.count("SELECT COUNT(*) FROM config c JOIN pessoas p ON p.id=c.pessoa_id WHERE p.conta_id=?", conta));
        assertEquals(5000.0, ((Number) db.val("SELECT c.renda_planejada FROM config c JOIN pessoas p ON p.id=c.pessoa_id WHERE p.conta_id=? AND p.nome='Ana'", conta)).doubleValue(), 1e-9);
        assertEquals(2L, db.count("SELECT COUNT(*) FROM meses m JOIN pessoas p ON p.id=m.pessoa_id WHERE p.conta_id=?", conta));
        // o lançamento da Ana aponta para a categoria e o cartão DELA (ids novos), não para os do arquivo
        Map<String, Object> l = db.row("SELECT l.*, c.pessoa_id AS cat_pessoa, k.pessoa_id AS cartao_pessoa FROM lancamentos l "
                + "JOIN categorias c ON c.id=l.categoria_id JOIN cartoes k ON k.id=l.cartao_id JOIN pessoas p ON p.id=l.pessoa_id "
                + "WHERE p.conta_id=? AND l.descricao='Mercado Alfa'", conta);
        assertEquals(l.get("pessoa_id"), l.get("cat_pessoa"));
        assertEquals(l.get("pessoa_id"), l.get("cartao_pessoa"));
        assertEquals(1L, db.count("SELECT COUNT(*) FROM parcelamentos pa JOIN pessoas p ON p.id=pa.pessoa_id WHERE p.conta_id=? AND pa.categoria_id IS NOT NULL", conta));
        assertEquals(1L, db.count("SELECT COUNT(*) FROM patrimonio pt JOIN pessoas p ON p.id=pt.pessoa_id WHERE p.conta_id=?", conta));
    }

    @Test
    void mercadoViraDaCasaComProdutosUnificadosEPagadorPreservado() throws Exception {
        long conta = novaConta();
        JsonNode raiz = json.readTree(BACKUP);
        tx.execute(st -> importador.importar(conta, raiz));
        // "Leite integral" e "leite integral" viram um produto só
        assertEquals(1L, db.count("SELECT COUNT(*) FROM mercado_produtos WHERE conta_id=?", conta));
        assertEquals(2L, db.count("SELECT COUNT(*) FROM mercado_itens WHERE conta_id=?", conta));
        // cada item continua ligado a quem pagou e ao lançamento dessa pessoa
        assertEquals(2L, db.count("SELECT COUNT(*) FROM mercado_itens i JOIN lancamentos l ON l.id=i.lancamento_id WHERE i.conta_id=? AND l.pessoa_id=i.pessoa_id", conta));
        // categoria de produto equivalente à geral pelo nome, e orçamento da casa
        assertEquals("Saúde", db.val("SELECT categoria_nome FROM mercado_categorias WHERE conta_id=? AND nome='Saúde'", conta));
        assertEquals(900.0, ((Number) db.val("SELECT orcamento FROM mercado_config WHERE conta_id=?", conta)).doubleValue(), 1e-9);
        assertEquals(1L, db.count("SELECT COUNT(*) FROM mercado_lista WHERE conta_id=?", conta));
        // e o resumo do ciclo enxerga os dois pagadores
        Map<String, Object> r = mercado.resumoCiclo(conta, 2026, 12, null);
        assertEquals(42.0, ((Number) r.get("total")).doubleValue(), 1e-9);
        @SuppressWarnings("unchecked") List<Map<String, Object>> porPessoa = (List<Map<String, Object>>) r.get("por_pessoa");
        assertEquals(2, porPessoa.size());
    }

    @Test
    void dadosDeInvestimentoDoArquivoSaoIgnorados() throws Exception {
        long conta = novaConta();
        JsonNode raiz = json.readTree(BACKUP);
        tx.execute(st -> importador.importar(conta, raiz));
        assertEquals(0L, db.count("SELECT COUNT(*) FROM invest_ativos a JOIN pessoas p ON p.id=a.pessoa_id WHERE p.conta_id=?", conta));
    }

    @Test
    void arquivoQueNaoEhBackupEhRecusado() throws Exception {
        long conta = novaConta();
        assertThrows(ErroApi.class, () -> importador.importar(conta, json.readTree("{\"formato\":\"outra-coisa\",\"tabelas\":{}}")));
        assertThrows(ErroApi.class, () -> importador.importar(conta, json.readTree("{\"formato\":\"gestao-financeira-backup\"}")));
    }

    @Test
    void importacaoEhAtomicaQuandoDaErro() throws Exception {
        long conta = novaConta();
        // categoria com nome gigante estoura o limite da coluna: nada do arquivo pode ficar pela metade
        JsonNode ruim = json.readTree(BACKUP.replace("\"nome\":\"Saúde\",\"descricao\"", "\"nome\":\"" + "x".repeat(500) + "\",\"descricao\""));
        assertThrows(Exception.class, () -> tx.execute(st -> importador.importar(conta, ruim)));
        assertEquals(0L, db.count("SELECT COUNT(*) FROM pessoas WHERE conta_id=?", conta));
        assertTrue(true);
    }
}
