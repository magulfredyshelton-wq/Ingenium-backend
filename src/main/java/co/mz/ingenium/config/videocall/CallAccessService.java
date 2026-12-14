package co.mz.ingenium.config.videocall;

import co.mz.ingenium.repository.ChatMessageRepository.ChatRoomRepository;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Decide quem pode entrar numa sala de chamada.
 * A sala de chamada é a própria conversa (ChatRoom): o nome da sala é o id da conversa.
 * Entram os dois participantes da conversa e, numa chamada de grupo, os convidados
 * que aceitaram o convite (guardados em memória só enquanto a chamada dura).
 */
@Service
public class CallAccessService {

    private final ChatRoomRepository rooms;

    /** sala -> convidados extra autorizados (chamada de grupo). */
    private final Map<UUID, Set<UUID>> guests = new ConcurrentHashMap<>();

    public CallAccessService(ChatRoomRepository rooms) {
        this.rooms = rooms;
    }

    public boolean canJoin(UUID userId, String room) {
        UUID roomId;
        try {
            roomId = UUID.fromString(room);
        } catch (IllegalArgumentException e) {
            return false; // o nome da sala não é um id de conversa
        }
        if (guests.getOrDefault(roomId, Set.of()).contains(userId)) {
            return true;
        }
        return rooms.findById(roomId)
                .map(r -> userId.equals(r.getUser1Id()) || userId.equals(r.getUser2Id()))
                .orElse(false);
    }

    /** O outro participante da conversa; vazio se a conversa não existe ou o utilizador não faz parte dela. */
    public Optional<UUID> otherParticipant(UUID roomId, UUID userId) {
        return rooms.findById(roomId).flatMap(r -> {
            if (userId.equals(r.getUser1Id())) {
                return Optional.ofNullable(r.getUser2Id());
            }
            if (userId.equals(r.getUser2Id())) {
                return Optional.ofNullable(r.getUser1Id());
            }
            return Optional.empty();
        });
    }

    /** Os dois já têm uma conversa? (só se pode adicionar à chamada quem já conhecemos no chat) */
    public boolean haveConversation(UUID a, UUID b) {
        return rooms.findBetween(a, b).isPresent();
    }

    public void allowGuest(UUID roomId, UUID userId) {
        guests.computeIfAbsent(roomId, k -> ConcurrentHashMap.newKeySet()).add(userId);
    }

    /** A chamada acabou: os convidados deixam de poder entrar. */
    public void clearGuests(UUID roomId) {
        guests.remove(roomId);
    }
}