package co.mz.ingenium.dto.Chat;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Uma linha do histórico de chamadas.
 * outgoing: fui eu que liguei. status: ENDED (atendida), MISSED (sem resposta/cancelada), REJECTED (recusada).
 */
public record CallHistoryDTO(
        UUID id,
        UUID roomId,
        UUID otherUserId,
        String otherUserName,
        String otherUserAvatarUrl,
        boolean outgoing,
        String status,
        boolean video,
        int seconds,
        LocalDateTime at) {
}