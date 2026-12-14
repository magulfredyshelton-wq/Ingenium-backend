package co.mz.ingenium.dto.community;

import co.mz.ingenium.dto.Feed.FeedItemDTO;
import co.mz.ingenium.dto.Feed.FeedTagDTO;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class CommunityDtos {

    private CommunityDtos() {}

    /** Criar ou editar (tags = slugs, até 5). */
    public record SaveRequest(
            @NotBlank @Size(min = 3, max = 80) String name,
            @Size(max = 1000) String description,
            @Size(max = 2000) String rules,
            @Size(max = 5) List<@Size(max = 80) String> tags
    ) {}

    /** role: ADMIN ou MEMBER (o dono muda-se com /transfer). */
    public record RoleRequest(String role) {}

    /** Cartão da lista de comunidades. */
    public record Summary(
            UUID id,
            String name,
            String description,
            long membersCount,
            long postsCount,
            String myRole,              // OWNER / ADMIN / MEMBER ou null se não sou membro
            List<FeedTagDTO> tags,
            int matchingTags,           // tags em comum com o meu perfil (para "sugeridas")
            OffsetDateTime createdAt
    ) {}

    /** Página da comunidade. */
    public record Detail(
            UUID id,
            String name,
            String description,
            String rules,
            UUID ownerId,
            String ownerName,
            long membersCount,
            long postsCount,
            String myRole,
            List<FeedTagDTO> tags,
            OffsetDateTime createdAt
    ) {}

    public record Member(
            UUID userId,
            String name,
            String username,
            String avatarKey,
            String role,
            OffsetDateTime joinedAt
    ) {}

    public record Page<T>(List<T> items, boolean hasMore) {}

    public record PostsPage(List<FeedItemDTO> items, boolean hasMore) {}
}