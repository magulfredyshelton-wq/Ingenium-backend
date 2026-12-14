package co.mz.ingenium.dto.jobs;

import java.util.List;
import java.util.UUID;

/** Resultado de GET /jobs/{postId}/fit: se o estudante pode candidatar-se e porquê. */
public record JobFitDTO(
        UUID postId,
        int score,                 // 0-100
        int minScore,
        boolean workTypeOk,
        List<String> commonTags,   // tags que já tens
        List<String> relatedTags,  // tags da mesma área que as tuas
        List<String> missingTags,  // tags que te faltam
        List<String> issues,       // motivos que impedem a candidatura
        boolean canApply,
        boolean alreadyApplied,
        int minMessage,
        int maxMessage
) {}