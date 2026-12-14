package co.mz.ingenium.call;

import co.mz.ingenium.config.videocall.CallAccessService;
import co.mz.ingenium.dto.Chat.ResponseMessageDTO;
import co.mz.ingenium.service.ChatService.MessagingService;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Regista as chamadas no histórico do chat e sabe quem está numa chamada.
 * Uma chamada aceite fica "ativa"; conta como ligada quando os dois estão na sala /call,
 * e acaba (com a duração) quando fica menos de 2 pessoas na sala.
 * Numa chamada de grupo os convidados também contam. Estado em memória.
 */
@Service
public class CallLogService {

    private static final Logger log = LoggerFactory.getLogger(CallLogService.class);

    /** Se depois de aceite os dois não chegarem a ligar-se neste tempo, a chamada é descartada. */
    private static final long CONNECT_TIMEOUT_SECONDS = 60;

    private static final class ActiveCall {
        final UUID roomId;
        final UUID callerId;
        final UUID calleeId;
        boolean video;
        final Set<UUID> guests = new HashSet<>();
        final Map<UUID, Integer> present = new HashMap<>(); // utilizador -> nº de sessões na sala
        Instant connectedAt;
        ScheduledFuture<?> connectTimer;

        ActiveCall(UUID roomId, UUID callerId, UUID calleeId, boolean video) {
            this.roomId = roomId;
            this.callerId = callerId;
            this.calleeId = calleeId;
            this.video = video;
        }
    }

    private final Object lock = new Object();
    private final Map<UUID, ActiveCall> active = new HashMap<>();

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "call-connect-timeout");
        t.setDaemon(true);
        return t;
    });

    private final MessagingService messagingService;
    private final SimpMessagingTemplate messaging;
    private final CallAccessService access;

    public CallLogService(MessagingService messagingService, SimpMessagingTemplate messaging,
                          CallAccessService access) {
        this.messagingService = messagingService;
        this.messaging = messaging;
        this.access = access;
    }

    /** O utilizador está numa chamada aceite (ainda a ligar ou já ligada)? */
    public boolean isInCall(UUID userId) {
        synchronized (lock) {
            for (ActiveCall call : active.values()) {
                if (call.callerId.equals(userId) || call.calleeId.equals(userId)
                        || call.guests.contains(userId)) {
                    return true;
                }
            }
            return false;
        }
    }

    /** O utilizador está mesmo dentro da sala desta chamada? (para poder convidar outros) */
    public boolean isPresent(UUID roomId, UUID userId) {
        synchronized (lock) {
            ActiveCall call = active.get(roomId);
            return call != null && call.present.containsKey(userId);
        }
    }

    /** A chamada é de vídeo? (vazio se não há chamada activa nesta sala) */
    public Optional<Boolean> isVideo(UUID roomId) {
        synchronized (lock) {
            ActiveCall call = active.get(roomId);
            return call == null ? Optional.empty() : Optional.of(call.video);
        }
    }

    /** Um convidado aceitou: passa a fazer parte da chamada. */
    public void addGuest(UUID roomId, UUID userId) {
        synchronized (lock) {
            ActiveCall call = active.get(roomId);
            if (call != null) {
                call.guests.add(userId);
            }
        }
    }

    /** Alguém ligou a câmara numa chamada de voz: fica registada como chamada de vídeo. */
    public void markVideo(UUID roomId) {
        synchronized (lock) {
            ActiveCall call = active.get(roomId);
            if (call != null) {
                call.video = true;
            }
        }
    }

    /** Chamado quando quem recebeu aceita. */
    public void onAccepted(UUID roomId, UUID callerId, UUID calleeId, boolean video) {
        synchronized (lock) {
            ActiveCall call = new ActiveCall(roomId, callerId, calleeId, video);
            call.connectTimer = scheduler.schedule(() -> dropIfNotConnected(roomId),
                    CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            active.put(roomId, call);
        }
    }

    /** Chamado pelo /call quando alguém entra na sala. */
    public void peerJoined(UUID roomId, UUID userId) {
        synchronized (lock) {
            ActiveCall call = active.get(roomId);
            if (call == null) {
                return; // entrou sem convite: não registamos
            }
            call.present.merge(userId, 1, Integer::sum);
            if (call.connectedAt == null
                    && call.present.containsKey(call.callerId)
                    && call.present.containsKey(call.calleeId)) {
                call.connectedAt = Instant.now();
                if (call.connectTimer != null) {
                    call.connectTimer.cancel(false);
                }
            }
        }
    }

    /** Chamado pelo /call quando alguém sai da sala (ou perde a ligação). */
    public void peerLeft(UUID roomId, UUID userId) {
        ActiveCall ended = null;
        int seconds = 0;

        synchronized (lock) {
            ActiveCall call = active.get(roomId);
            if (call == null) {
                return;
            }
            call.present.computeIfPresent(userId, (k, v) -> v > 1 ? v - 1 : null);
            if (!call.present.containsKey(userId)) {
                call.guests.remove(userId); // um convidado que saiu já pode receber outras chamadas
            }

            if (call.connectedAt != null && call.present.size() < 2) {
                // Estavam ligados e ficou menos de 2 pessoas: a chamada terminou.
                seconds = (int) Math.max(0, Duration.between(call.connectedAt, Instant.now()).getSeconds());
                active.remove(roomId);
                ended = call;
            } else if (call.connectedAt == null && call.present.isEmpty()) {
                // Aceite mas nunca chegaram a ligar-se: descarta sem registo.
                if (call.connectTimer != null) {
                    call.connectTimer.cancel(false);
                }
                active.remove(roomId);
                access.clearGuests(roomId);
            }
        }

        if (ended != null) {
            access.clearGuests(ended.roomId);
            record(ended.roomId, ended.callerId, ended.calleeId,
                    CallRecordCodec.encode("ENDED", ended.video, seconds));
        }
    }

    /** Ninguém atendeu, ou quem ligou desistiu. */
    public void recordMissed(UUID roomId, UUID callerId, UUID calleeId, boolean video) {
        record(roomId, callerId, calleeId, CallRecordCodec.encode("MISSED", video, 0));
    }

    /** Quem recebeu recusou. */
    public void recordRejected(UUID roomId, UUID callerId, UUID calleeId, boolean video) {
        record(roomId, callerId, calleeId, CallRecordCodec.encode("REJECTED", video, 0));
    }

    private void dropIfNotConnected(UUID roomId) {
        synchronized (lock) {
            ActiveCall call = active.get(roomId);
            if (call != null && call.connectedAt == null) {
                active.remove(roomId);
                access.clearGuests(roomId);
            }
        }
    }

    /** Guarda a mensagem CALL (remetente = quem ligou) e entrega-a aos dois em tempo real. */
    private void record(UUID roomId, UUID callerId, UUID calleeId, String payload) {
        try {
            ResponseMessageDTO dto = messagingService.recordCall(roomId, callerId, payload);
            messaging.convertAndSendToUser(callerId.toString(), "/queue/messages", dto);
            messaging.convertAndSendToUser(calleeId.toString(), "/queue/messages", dto);
        } catch (Exception e) {
            log.warn("Não foi possível registar a chamada da sala {}: {}", roomId, e.getMessage());
        }
    }

    @PreDestroy
    void shutdown() {
        scheduler.shutdownNow();
    }
}