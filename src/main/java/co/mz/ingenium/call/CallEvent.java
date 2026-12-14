package co.mz.ingenium.call;

import java.util.UUID;

/**
 * Aviso enviado para /user/queue/calls.
 * type: incoming | ringing | accepted | rejected | cancelled | missed | busy | handled-elsewhere | error
 *       e, para quem convida alguém para uma chamada de grupo:
 *       member-ringing | member-accepted | member-rejected | member-missed | member-busy
 * from/fromName: a outra pessoa (em "incoming" é quem liga; nos "member-*" é o convidado).
 * reason: em "error" (forbidden, no-invite); em "incoming" vale "group" quando é um convite
 *         para entrar numa chamada de grupo que já está a decorrer.
 */
public record CallEvent(String type, UUID roomId, UUID from, String fromName, boolean video, String reason) {

    static CallEvent of(String type, UUID roomId, UUID from, String fromName, boolean video) {
        return new CallEvent(type, roomId, from, fromName, video, null);
    }

    static CallEvent error(UUID roomId, String reason) {
        return new CallEvent("error", roomId, null, null, false, reason);
    }

    static CallEvent busy(UUID roomId) {
        return new CallEvent("busy", roomId, null, null, false, null);
    }
}