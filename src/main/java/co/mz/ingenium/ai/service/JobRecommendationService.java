package co.mz.ingenium.ai.service;

import co.mz.ingenium.ai.core.AiPromptExecutor;
import co.mz.ingenium.ai.core.AiRequestContext;
import co.mz.ingenium.ai.core.IngeniumPersona;
import co.mz.ingenium.ai.dto.RecomendacaoDtos.Explicacao;
import co.mz.ingenium.ai.dto.RecomendacaoDtos.Explicacoes;
import co.mz.ingenium.ai.dto.RecomendacaoDtos.HistoricoItem;
import co.mz.ingenium.ai.dto.RecomendacaoDtos.VagaRecomendada;
import co.mz.ingenium.ai.exception.IngeniumException;
import co.mz.ingenium.ai.exception.RecursoNaoEncontradoException;
import co.mz.ingenium.ai.model.EntidadeIndexada;
import co.mz.ingenium.ai.model.Recomendacao;
import co.mz.ingenium.ai.model.Tag;
import co.mz.ingenium.ai.model.TipoEntidade;
import co.mz.ingenium.ai.repository.EntidadeIndexadaRepository;
import co.mz.ingenium.ai.repository.RecomendacaoRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static co.mz.ingenium.ai.core.AiConstants.*;

/**
 * Recomendar vagas é um problema de ORDENAÇÃO, não de conversa. A ordem é calculada com
 * números (similaridade dos embeddings + cobertura de competências) e a LLM só entra no fim,
 * para EXPLICAR — se a LLM falhar, as recomendações continuam a sair.
 */
@Service
public class JobRecommendationService {

    private static final Logger log = LoggerFactory.getLogger(JobRecommendationService.class);
    // Peso da similaridade semântica na pontuação final
    private static final double PESO_SIMILARIDADE = 0.65;
    // Peso da cobertura de competências
    private static final double PESO_COBERTURA = 0.35;
    // Quantos pedaços de vagas pedir ao pgvector antes de ordenar
    private static final int CANDIDATOS = 40;
    // Crédito dado a uma tag que o estudante não tem, mas que é da mesma tag-mãe
    private static final double PESO_MESMA_AREA = 0.4;
    // Rigor: similaridade mínima pedida ao pgvector (antes aceitava tudo com 0.0)
    private static final double LIMIAR_SIMILARIDADE = 0.30;
    // Rigor: pontuação final mínima para uma vaga ser recomendada
    private static final double PONTUACAO_MINIMA = 0.45;
    // Rigor: cobertura mínima de competências quando a vaga pede tags
    private static final double COBERTURA_MINIMA = 0.25;

    private final PesquisaSemanticaService pesquisa;
    private final EntidadeIndexadaRepository entidades;
    private final RecomendacaoRepository historico;
    private final AiPromptExecutor executor;
    private final IngeniumPersona persona;

    public JobRecommendationService(PesquisaSemanticaService pesquisa, EntidadeIndexadaRepository entidades,
                                    RecomendacaoRepository historico, AiPromptExecutor executor,
                                    IngeniumPersona persona) {
        this.pesquisa = pesquisa;
        this.entidades = entidades;
        this.historico = historico;
        this.executor = executor;
        this.persona = persona;
    }

    /** Recomenda até "limite" vagas; se explicar=true pede ao Ingenium uma frase por vaga. */
    public List<VagaRecomendada> recomendar(String utilizadorId, int limite, boolean explicar) {
        int n = Math.max(1, Math.min(limite, 20));
        EntidadeIndexada perfil = carregarPerfil(utilizadorId);
        FilterExpressionBuilder b = new FilterExpressionBuilder();
        // Pesquisa semântica com limiar mínimo
        List<Document> docs = pesquisa.pesquisar(perfil.getTexto(),
                b.eq(META_TIPO, TipoEntidade.VAGA.name()).build(), CANDIDATOS, LIMIAR_SIMILARIDADE);
        // Uma vaga pode ter vários pedaços: fica a melhor pontuação de cada
        Map<String, Double> melhorPorVaga = new LinkedHashMap<>();
        for (Document d : docs) {
            melhorPorVaga.merge(String.valueOf(d.getMetadata().get(META_REFERENCIA)),
                    PesquisaSemanticaService.pontuacao(d), Math::max);
        }
        if (melhorPorVaga.isEmpty()) {
            return List.of();
        }
        // Vagas com os conceitos numa só consulta (só as ativas)
        Map<String, EntidadeIndexada> vagas = entidades.comTags(TipoEntidade.VAGA, melhorPorVaga.keySet()).stream()
                .filter(EntidadeIndexada::isAtiva)
                .collect(Collectors.toMap(EntidadeIndexada::getReferenciaId, Function.identity()));
        Set<UUID> meus = perfil.getTags().stream().map(Tag::getId).collect(Collectors.toSet());
        Set<UUID> minhasAreas = perfil.getTags().stream().map(Tag::getCategoriaId).collect(Collectors.toSet());

        List<VagaRecomendada> lista = new ArrayList<>();
        for (Map.Entry<String, Double> entrada : melhorPorVaga.entrySet()) {
            EntidadeIndexada vaga = vagas.get(entrada.getKey());
            if (vaga == null) {
                continue;
            }
            Set<Tag> pedidas = vaga.getTags();
            List<String> comum = pedidas.stream().filter(c -> meus.contains(c.getId())).map(Tag::getName).sorted().toList();
            List<String> falta = pedidas.stream().filter(c -> !meus.contains(c.getId())).map(Tag::getName).sorted().toList();
            long mesmaArea = pedidas.stream()
                    .filter(t -> !meus.contains(t.getId()) && minhasAreas.contains(t.getCategoriaId())).count();
            double cobertura = pedidas.isEmpty() ? 0.0 : (comum.size() + PESO_MESMA_AREA * mesmaArea) / pedidas.size();
            double similaridade = entrada.getValue();
            double pontuacao = pedidas.isEmpty()
                    ? similaridade
                    : PESO_SIMILARIDADE * similaridade + PESO_COBERTURA * cobertura;

            // Rigor: fora se não tiver competências suficientes ou se a pontuação for baixa
            if (!pedidas.isEmpty() && cobertura < COBERTURA_MINIMA) {
                continue;
            }
            if (pontuacao < PONTUACAO_MINIMA) {
                continue;
            }

            lista.add(new VagaRecomendada(vaga.getReferenciaId(), vaga.getTitulo(), arredondar(pontuacao),
                    arredondar(similaridade), arredondar(cobertura), comum, falta, null));
        }

        lista.sort(Comparator.comparingDouble(VagaRecomendada::pontuacao).reversed());
        List<VagaRecomendada> top = new ArrayList<>(lista.subList(0, Math.min(n, lista.size())));
        if (explicar && !top.isEmpty()) {
            top = comExplicacoes(utilizadorId, perfil, top, vagas);
        }
        guardarHistorico(utilizadorId, top);
        return top;
    }

    /** Últimas recomendações feitas ao estudante. */
    public List<HistoricoItem> historico(String utilizadorId) {
        return historico.findTop20ByUtilizadorIdOrderByCriadaEmDesc(utilizadorId).stream()
                .map(r -> new HistoricoItem(r.getTipo(), r.getAlvoId(), r.getPontuacao(), r.getExplicacao(), r.getCriadaEm()))
                .toList();
    }

    // Pede à LLM uma explicação curta por vaga (se falhar, devolve sem explicação)
    private List<VagaRecomendada> comExplicacoes(String utilizadorId, EntidadeIndexada perfil,
                                                 List<VagaRecomendada> top, Map<String, EntidadeIndexada> vagas) {
        String sistema = persona.identidade() + """

                TAREFA: explicar ao estudante, em 1 ou 2 frases por vaga, porque cada vaga lhe foi \
                recomendada. Usa as competências em comum e sê honesto sobre o que falta, sugerindo \
                como o conseguir. Usa exatamente o mesmo "id" de cada vaga.
                """;
        StringBuilder dados = new StringBuilder("PERFIL DO ESTUDANTE:\n").append(perfil.getTexto()).append("\n\nVAGAS:\n");
        for (VagaRecomendada v : top) {
            String texto = vagas.get(v.vagaId()).getTexto();
            dados.append("- id: ").append(v.vagaId()).append('\n')
                    .append("  descrição: ").append(texto.length() > 700 ? texto.substring(0, 700) : texto).append('\n')
                    .append("  competências em comum: ").append(v.competenciasEmComum()).append('\n')
                    .append("  competências em falta: ").append(v.competenciasEmFalta()).append('\n');
        }
        try {
            Explicacoes resposta = executor.executarEstruturado(
                    AiRequestContext.iniciar(utilizadorId, SERVICO_VAGAS), sistema, dados.toString(), Explicacoes.class);
            Map<String, String> porId = new HashMap<>();
            if (resposta.itens() != null) {
                for (Explicacao e : resposta.itens()) {
                    if (e != null && e.id() != null && e.texto() != null) porId.put(e.id().trim(), e.texto().strip());
                }
            }
            return top.stream().map(v -> new VagaRecomendada(v.vagaId(), v.titulo(), v.pontuacao(), v.similaridade(),
                    v.coberturaCompetencias(), v.competenciasEmComum(), v.competenciasEmFalta(), porId.get(v.vagaId()))).toList();
        } catch (IngeniumException e) {
            log.warn("Recomendações sem explicação: {}", e.getMessage());
            return top;
        }
    }

    // Grava o histórico (uma falha aqui não estraga a resposta)
    private void guardarHistorico(String utilizadorId, List<VagaRecomendada> top) {
        try {
            historico.saveAll(top.stream()
                    .map(v -> new Recomendacao(utilizadorId, "VAGA", v.vagaId(), v.pontuacao(), v.explicacao()))
                    .toList());
        } catch (RuntimeException e) {
            log.warn("Não foi possível guardar o histórico: {}", e.getMessage());
        }
    }

    // Perfil com conceitos ou 404
    private EntidadeIndexada carregarPerfil(String utilizadorId) {
        return entidades.comTags(TipoEntidade.PERFIL, List.of(utilizadorId)).stream().findFirst()
                .orElseThrow(() -> new RecursoNaoEncontradoException(
                        "O teu perfil ainda não foi enviado ao Ingenium. Completa o perfil e tenta de novo."));
    }

    // 3 casas decimais
    static double arredondar(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }
}