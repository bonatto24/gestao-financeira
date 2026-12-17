package com.gestaofinanceira.fin;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/** Dados iniciais de cada pessoa: configuração 50/20/30 e categorias padrão. */
@Component
public class Seed {

    public static final String[] CORES_PESSOAS = {"#2b3fd0", "#0fa3a3", "#c2417c", "#d9822b", "#6a4fd1", "#1f9d63"};

    /** emoji, nome, descrição */
    static final List<String[]> CATEGORIAS_PADRAO = List.of(
            new String[]{"🛒", "Mercado", "Compras de supermercado: alimentos, bebidas e itens de limpeza."},
            new String[]{"⚠️", "Necessidades", "Farmácia, higiene pessoal e itens essenciais da casa."},
            new String[]{"📱", "Eletrônicos", "Celular, computador, acessórios, consertos e telefonia."},
            new String[]{"🐶", "Pet", "Ração, veterinário, vacinas, banho e acessórios."},
            new String[]{"👚", "Roupas", "Roupas, calçados e acessórios."},
            new String[]{"💅", "Beleza", "Salão, manicure, maquiagem e cuidados pessoais."},
            new String[]{"🎁", "Presente", "Presentes para amigos e família."},
            new String[]{"💊", "Saúde", "Consultas, planos de saúde, suplementos e academia."},
            new String[]{"🤷", "Outros", "Gastos eventuais que não cabem nas outras categorias."},
            new String[]{"🧠", "Desenvolvimento", "Cursos, livros e tudo que ajuda a crescer."},
            new String[]{"🚗", "Transporte", "Combustível, manutenção, seguro do carro e transporte público."},
            new String[]{"🍽️", "Comida fora", "Restaurantes, lanches e padarias."},
            new String[]{"🏖️", "Lazer", "Cinema, festas, passeios e viagens."},
            new String[]{"🏠", "Moradia", "Aluguel, condomínio, água, luz, gás e internet."},
            new String[]{"🧾", "Contas", "IPVA, IPTU, impostos e taxas."},
            new String[]{"📈", "Investimento", "Aportes em investimentos e previdência."},
            new String[]{"🎓", "Educação", "Escola, faculdade e mensalidades."},
            new String[]{"🤝", "Dívida", "Empréstimos, financiamentos e renegociações."},
            new String[]{"💼", "Negócio", "Projetos pessoais e empresa."},
            new String[]{"💸", "Receita", "Salário, rendas extras, aluguéis recebidos e benefícios."},
            new String[]{"🧾", "Fatura do Cartão", "Pagamento da fatura do cartão de crédito."},
            new String[]{"🔁", "Transferência", "PIX, TED e DOC para outras pessoas ou contas."},
            new String[]{"🚖", "Uber/99", "Corridas por aplicativo."},
            new String[]{"🍔", "iFood", "Pedidos de delivery por aplicativo."},
            new String[]{"🎬", "Assinaturas", "Streaming, música, nuvem e outras cobranças recorrentes."},
            new String[]{"🤲", "Dízimo/Doações", "Dízimos, ofertas e doações."},
            new String[]{"👶", "Filhos", "Gastos com filhos em geral."},
            new String[]{"🛋️", "Casa/Mobília", "Móveis, eletrodomésticos, decoração e utensílios."});

    private final Db db;

    public Seed(Db db) {
        this.db = db;
    }

    /** Cria a pessoa (com config e categorias padrão) dentro da conta e devolve o id. */
    public long criarPessoa(long contaId, String nome, String cor) {
        nome = nome == null ? "" : nome.trim();
        if (nome.isEmpty()) {
            throw new IllegalArgumentException("Informe o nome da pessoa.");
        }
        if (cor == null) {
            long n = db.count("SELECT COUNT(*) FROM pessoas WHERE conta_id=?", contaId);
            cor = CORES_PESSOAS[(int) (n % CORES_PESSOAS.length)];
        }
        long pid = db.insert("pessoas", Map.of("conta_id", contaId, "nome", nome, "cor", cor));
        db.exec("INSERT INTO config (pessoa_id) VALUES (?)", pid);
        int ordem = 0;
        for (String[] c : CATEGORIAS_PADRAO) {
            db.exec("INSERT INTO categorias (pessoa_id, emoji, nome, descricao, ordem, itens) VALUES (?,?,?,?,?,?)",
                    pid, c[0], c[1], c[2], ordem++, "Mercado".equals(c[1]) ? 1 : 0);
        }
        return pid;
    }
}
