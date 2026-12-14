package co.mz.ingenium.call;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** Convidar alguém (userId) para a chamada que está a decorrer na sala roomId. */
public record CallAddRequest(@NotNull UUID roomId, @NotNull UUID userId) {
}