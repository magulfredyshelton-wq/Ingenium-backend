package co.mz.ingenium.service.community;

import co.mz.ingenium.dto.Feed.FeedItemDTO;
import co.mz.ingenium.dto.Feed.FeedTagDTO;
import co.mz.ingenium.dto.community.CommunityDtos.Detail;
import co.mz.ingenium.dto.community.CommunityDtos.Member;
import co.mz.ingenium.dto.community.CommunityDtos.Page;
import co.mz.ingenium.dto.community.CommunityDtos.PostsPage;
import co.mz.ingenium.dto.community.CommunityDtos.SaveRequest;
import co.mz.ingenium.dto.community.CommunityDtos.Summary;
import co.mz.ingenium.repository.Feed.FeedItemRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Comunidades: qualquer pessoa cria; quem cria fica DONO.
 * DONO   – edita, apaga, promove/despromove admins, remove membros, transfere a comunidade.
 * ADMIN  – edita, remove membros (não admins) e remove publicações da comunidade.
 * MEMBER – publica e sai quando quiser.
 */
@Service
public class CommunityService {

    private static final int PAGE = 20;

    private final NamedParameterJdbcTemplate jdbc;
    private final FeedItemRepository items;

    public CommunityService(NamedParameterJdbcTemplate jdbc, FeedItemRepository items) {
        this.jdbc = jdbc;
        this.items = items;
    }

    // ---------- listar ----------

    /** scope = mine (as minhas) ou discover (sugeridas: as que têm mais tags em comum comigo primeiro). */
    @Transactional(readOnly = true)
    public Page<Summary> list(UUID me, String scope, String query, int page) {
        boolean mine = "mine".equalsIgnoreCase(scope);
        String term = query == null ? "" : query.strip().toLowerCase();
        if (term.length() > 100) {
            throw new IllegalArgumentException("Pesquisa demasiado longa.");
        }
        int safePage = Math.min(Math.max(page, 0), 10_000);

        String sql = """
                SELECT c.id, c.name, c.description, c.created_at,
                       (SELECT count(*) FROM community_member m WHERE m.community_id = c.id) AS members,
                       (SELECT count(*) FROM post p
                        WHERE p.community_id = c.id AND p.deleted_at IS NULL AND p.archived_at IS NULL) AS posts,
                       my.role AS my_role,
                       (SELECT count(*) FROM community_tag ct
                        WHERE ct.community_id = c.id
                          AND ct.tag_id IN (SELECT tag_id FROM user_tag WHERE user_id = :me)) AS matching
                FROM community c
                LEFT JOIN community_member my ON my.community_id = c.id AND my.user_id = :me
                WHERE c.deleted_at IS NULL
                  AND (:mine = false OR my.user_id IS NOT NULL)
                  AND (:q = ''
                       OR lower(c.name) LIKE :like
                       OR lower(COALESCE(c.description, '')) LIKE :like
                       OR EXISTS (SELECT 1 FROM community_tag ct2 JOIN tag t ON t.id = ct2.tag_id
                                  WHERE ct2.community_id = c.id AND lower(t.name) LIKE :like))
                ORDER BY %s
                LIMIT :limit OFFSET :offset
                """.formatted(mine
                ? "c.name"
                : "(my.user_id IS NOT NULL), matching DESC, members DESC, c.created_at DESC");

        List<Summary> rows = jdbc.query(sql, new MapSqlParameterSource()
                        .addValue("me", me)
                        .addValue("mine", mine)
                        .addValue("q", term)
                        .addValue("like", "%" + term + "%")
                        .addValue("limit", PAGE + 1)
                        .addValue("offset", safePage * PAGE),
                (rs, n) -> new Summary(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getString("description"),
                        rs.getLong("members"),
                        rs.getLong("posts"),
                        rs.getString("my_role"),
                        List.of(),
                        rs.getInt("matching"),
                        rs.getObject("created_at", OffsetDateTime.class)));

        boolean hasMore = rows.size() > PAGE;
        List<Summary> pageRows = rows.stream().limit(PAGE).toList();
        Map<UUID, List<FeedTagDTO>> tags = tagsOf(pageRows.stream().map(Summary::id).toList());

        return new Page<>(pageRows.stream()
                .map(s -> new Summary(s.id(), s.name(), s.description(), s.membersCount(), s.postsCount(),
                        s.myRole(), tags.getOrDefault(s.id(), List.of()), s.matchingTags(), s.createdAt()))
                .toList(), hasMore);
    }

    @Transactional(readOnly = true)
    public Detail get(UUID me, UUID communityId) {
        List<Detail> rows = jdbc.query("""
                SELECT c.id, c.name, c.description, c.rules, c.owner_id, c.created_at,
                       COALESCE(s.full_name, co.company_name, u.username) AS owner_name,
                       (SELECT count(*) FROM community_member m WHERE m.community_id = c.id) AS members,
                       (SELECT count(*) FROM post p
                        WHERE p.community_id = c.id AND p.deleted_at IS NULL AND p.archived_at IS NULL) AS posts,
                       my.role AS my_role
                FROM community c
                JOIN usuario u        ON u.id = c.owner_id
                LEFT JOIN students s  ON s.id = u.id
                LEFT JOIN company co  ON co.id = u.id
                LEFT JOIN community_member my ON my.community_id = c.id AND my.user_id = :me
                WHERE c.id = :id AND c.deleted_at IS NULL
                """, Map.of("id", communityId, "me", me),
                (rs, n) -> new Detail(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getString("description"),
                        rs.getString("rules"),
                        rs.getObject("owner_id", UUID.class),
                        rs.getString("owner_name"),
                        rs.getLong("members"),
                        rs.getLong("posts"),
                        rs.getString("my_role"),
                        List.of(),
                        rs.getObject("created_at", OffsetDateTime.class)));

        if (rows.isEmpty()) {
            throw new IllegalArgumentException("Comunidade não encontrada.");
        }

        Detail d = rows.get(0);
        return new Detail(d.id(), d.name(), d.description(), d.rules(), d.ownerId(), d.ownerName(),
                d.membersCount(), d.postsCount(), d.myRole(),
                tagsOf(List.of(d.id())).getOrDefault(d.id(), List.of()), d.createdAt());
    }

    // ---------- criar / editar / apagar ----------

    @Transactional
    public Detail create(UUID me, SaveRequest req) {
        String name = cleanName(req.name());
        UUID id = UUID.randomUUID();

        try {
            jdbc.update("""
                    INSERT INTO community (id, name, description, rules, owner_id)
                    VALUES (:id, :name, :description, :rules, :owner)
                    """, new MapSqlParameterSource()
                    .addValue("id", id)
                    .addValue("name", name)
                    .addValue("description", clean(req.description(), 1000), Types.VARCHAR)
                    .addValue("rules", clean(req.rules(), 2000), Types.VARCHAR)
                    .addValue("owner", me));
        } catch (DuplicateKeyException e) {
            throw new IllegalArgumentException("Já existe uma comunidade com esse nome.");
        }

        jdbc.update("""
                INSERT INTO community_member (community_id, user_id, role)
                VALUES (:id, :me, 'OWNER')
                """, Map.of("id", id, "me", me));

        replaceTags(id, req.tags());
        return get(me, id);
    }

    @Transactional
    public Detail update(UUID me, UUID communityId, SaveRequest req) {
        requireRole(me, communityId, "OWNER", "ADMIN");

        try {
            jdbc.update("""
                    UPDATE community
                    SET name = :name, description = :description, rules = :rules, updated_at = now()
                    WHERE id = :id AND deleted_at IS NULL
                    """, new MapSqlParameterSource()
                    .addValue("id", communityId)
                    .addValue("name", cleanName(req.name()))
                    .addValue("description", clean(req.description(), 1000), Types.VARCHAR)
                    .addValue("rules", clean(req.rules(), 2000), Types.VARCHAR));
        } catch (DuplicateKeyException e) {
            throw new IllegalArgumentException("Já existe uma comunidade com esse nome.");
        }

        replaceTags(communityId, req.tags());
        return get(me, communityId);
    }

    /** Só o dono. As publicações ficam escondidas (a comunidade é marcada como apagada). */
    @Transactional
    public void delete(UUID me, UUID communityId) {
        requireRole(me, communityId, "OWNER");
        jdbc.update("UPDATE community SET deleted_at = now() WHERE id = :id",
                Map.of("id", communityId));
    }

    // ---------- membros ----------

    @Transactional
    public void join(UUID me, UUID communityId) {
        assertExists(communityId);
        jdbc.update("""
                INSERT INTO community_member (community_id, user_id, role)
                VALUES (:id, :me, 'MEMBER')
                ON CONFLICT (community_id, user_id) DO NOTHING
                """, Map.of("id", communityId, "me", me));
    }

    @Transactional
    public void leave(UUID me, UUID communityId) {
        String role = roleOf(me, communityId);
        if (role == null) {
            return;
        }
        if ("OWNER".equals(role)) {
            throw new IllegalArgumentException(
                    "És o dono: transfere a comunidade a outro membro ou apaga-a antes de sair.");
        }
        jdbc.update("DELETE FROM community_member WHERE community_id = :id AND user_id = :me",
                Map.of("id", communityId, "me", me));
    }

    @Transactional(readOnly = true)
    public Page<Member> members(UUID communityId, String query, int page) {
        assertExists(communityId);
        String term = query == null ? "" : query.strip().toLowerCase();
        int safePage = Math.min(Math.max(page, 0), 10_000);

        List<Member> rows = jdbc.query("""
                SELECT m.user_id, m.role, m.joined_at, u.username,
                       COALESCE(s.full_name, c.company_name, u.username) AS name,
                       f.storage_key AS avatar_key
                FROM community_member m
                JOIN usuario u       ON u.id = m.user_id
                LEFT JOIN students s ON s.id = u.id
                LEFT JOIN company c  ON c.id = u.id
                LEFT JOIN file f     ON f.id = u.avatar_file_id
                WHERE m.community_id = :id
                  AND (:q = '' OR lower(COALESCE(s.full_name, c.company_name, '') || ' ' || u.username) LIKE :like)
                ORDER BY CASE m.role WHEN 'OWNER' THEN 0 WHEN 'ADMIN' THEN 1 ELSE 2 END,
                         lower(COALESCE(s.full_name, c.company_name, u.username))
                LIMIT :limit OFFSET :offset
                """, Map.of(
                        "id", communityId,
                        "q", term,
                        "like", "%" + term + "%",
                        "limit", PAGE + 1,
                        "offset", safePage * PAGE),
                (rs, n) -> new Member(
                        rs.getObject("user_id", UUID.class),
                        rs.getString("name"),
                        rs.getString("username"),
                        rs.getString("avatar_key"),
                        rs.getString("role"),
                        rs.getObject("joined_at", OffsetDateTime.class)));

        return new Page<>(rows.stream().limit(PAGE).toList(), rows.size() > PAGE);
    }

    /** Só o dono promove (ADMIN) ou despromove (MEMBER). */
    @Transactional
    public void setRole(UUID me, UUID communityId, UUID target, String role) {
        requireRole(me, communityId, "OWNER");
        if (!"ADMIN".equals(role) && !"MEMBER".equals(role)) {
            throw new IllegalArgumentException("Papel inválido.");
        }
        if (me.equals(target)) {
            throw new IllegalArgumentException("Não podes mudar o teu próprio papel.");
        }
        int rows = jdbc.update("""
                UPDATE community_member SET role = :role
                WHERE community_id = :id AND user_id = :target AND role <> 'OWNER'
                """, Map.of("role", role, "id", communityId, "target", target));
        if (rows == 0) {
            throw new IllegalArgumentException("Membro não encontrado.");
        }
    }

    /** Dono remove qualquer um; admin só remove membros normais. */
    @Transactional
    public void removeMember(UUID me, UUID communityId, UUID target) {
        String myRole = requireRole(me, communityId, "OWNER", "ADMIN");
        String targetRole = roleOf(target, communityId);

        if (targetRole == null) {
            throw new IllegalArgumentException("Membro não encontrado.");
        }
        if ("OWNER".equals(targetRole) || me.equals(target)) {
            throw new IllegalArgumentException("Não podes remover este membro.");
        }
        if ("ADMIN".equals(myRole) && !"MEMBER".equals(targetRole)) {
            throw new IllegalArgumentException("Só o dono pode remover administradores.");
        }

        jdbc.update("DELETE FROM community_member WHERE community_id = :id AND user_id = :target",
                Map.of("id", communityId, "target", target));
    }

    /** O dono passa a comunidade a outro membro e fica administrador. */
    @Transactional
    public void transfer(UUID me, UUID communityId, UUID target) {
        requireRole(me, communityId, "OWNER");
        if (me.equals(target) || roleOf(target, communityId) == null) {
            throw new IllegalArgumentException("Escolhe outro membro da comunidade.");
        }

        // primeiro sai o dono actual (o índice só permite um OWNER)
        jdbc.update("UPDATE community_member SET role = 'ADMIN' WHERE community_id = :id AND user_id = :me",
                Map.of("id", communityId, "me", me));
        jdbc.update("UPDATE community_member SET role = 'OWNER' WHERE community_id = :id AND user_id = :target",
                Map.of("id", communityId, "target", target));
        jdbc.update("UPDATE community SET owner_id = :target, updated_at = now() WHERE id = :id",
                Map.of("id", communityId, "target", target));
    }

    // ---------- publicações ----------

    @Transactional(readOnly = true)
    public PostsPage posts(UUID me, UUID communityId, int page) {
        assertExists(communityId);
        int safePage = Math.min(Math.max(page, 0), 10_000);

        List<UUID> ids = jdbc.query("""
                SELECT id FROM post
                WHERE community_id = :id
                  AND deleted_at IS NULL
                  AND archived_at IS NULL
                ORDER BY created_at DESC
                LIMIT :limit OFFSET :offset
                """, Map.of("id", communityId, "limit", PAGE + 1, "offset", safePage * PAGE),
                (rs, n) -> rs.getObject("id", UUID.class));

        List<UUID> pageIds = ids.stream().limit(PAGE).toList();
        Map<UUID, FeedItemDTO> details = items.findItems(pageIds, me);

        return new PostsPage(
                pageIds.stream().map(details::get).filter(Objects::nonNull).toList(),
                ids.size() > PAGE);
    }

    /** Moderação: dono/admin remove uma publicação da comunidade. */
    @Transactional
    public void removePost(UUID me, UUID communityId, UUID postId) {
        requireRole(me, communityId, "OWNER", "ADMIN");
        int rows = jdbc.update("""
                UPDATE post SET deleted_at = now()
                WHERE id = :post AND community_id = :id AND deleted_at IS NULL
                """, Map.of("post", postId, "id", communityId));
        if (rows == 0) {
            throw new IllegalArgumentException("Publicação não encontrada nesta comunidade.");
        }
        jdbc.update("DELETE FROM notification WHERE post_id = :post", Map.of("post", postId));
    }

    // ---------- auxiliares ----------

    private String roleOf(UUID user, UUID communityId) {
        List<String> roles = jdbc.query("""
                SELECT m.role FROM community_member m
                JOIN community c ON c.id = m.community_id
                WHERE m.community_id = :id AND m.user_id = :user AND c.deleted_at IS NULL
                """, Map.of("id", communityId, "user", user),
                (rs, n) -> rs.getString("role"));
        return roles.isEmpty() ? null : roles.get(0);
    }

    private String requireRole(UUID me, UUID communityId, String... allowed) {
        assertExists(communityId);
        String role = roleOf(me, communityId);
        for (String a : allowed) {
            if (a.equals(role)) {
                return role;
            }
        }
        throw new IllegalArgumentException("Não tens permissão para fazer isto nesta comunidade.");
    }

    private void assertExists(UUID communityId) {
        Integer n = jdbc.queryForObject(
                "SELECT count(*) FROM community WHERE id = :id AND deleted_at IS NULL",
                Map.of("id", communityId), Integer.class);
        if (n == null || n == 0) {
            throw new IllegalArgumentException("Comunidade não encontrada.");
        }
    }

    private void replaceTags(UUID communityId, List<String> slugs) {
        jdbc.update("DELETE FROM community_tag WHERE community_id = :id", Map.of("id", communityId));
        if (slugs == null || slugs.isEmpty()) {
            return;
        }

        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String s : slugs) {
            if (s != null && !s.isBlank()) unique.add(s.strip().toLowerCase());
            if (unique.size() == 5) break;
        }
        if (unique.isEmpty()) {
            return;
        }

        jdbc.update("""
                INSERT INTO community_tag (community_id, tag_id)
                SELECT :id, t.id FROM tag t WHERE t.active = true AND t.slug IN (:slugs)
                ON CONFLICT DO NOTHING
                """, Map.of("id", communityId, "slugs", new ArrayList<>(unique)));
    }

    private Map<UUID, List<FeedTagDTO>> tagsOf(List<UUID> ids) {
        Map<UUID, List<FeedTagDTO>> result = new HashMap<>();
        if (ids.isEmpty()) {
            return result;
        }
        jdbc.query("""
                SELECT ct.community_id, t.slug, t.name
                FROM community_tag ct JOIN tag t ON t.id = ct.tag_id
                WHERE ct.community_id IN (:ids)
                ORDER BY t.name
                """, Map.of("ids", ids), (RowCallbackHandler) rs -> {
            result.computeIfAbsent(rs.getObject("community_id", UUID.class), k -> new ArrayList<>())
                    .add(new FeedTagDTO(rs.getString("slug"), rs.getString("name")));
        });
        return result;
    }

    private static String cleanName(String value) {
        String name = value == null ? "" : value.strip().replaceAll("\\s+", " ");
        if (name.length() < 3 || name.length() > 80) {
            throw new IllegalArgumentException("O nome deve ter entre 3 e 80 caracteres.");
        }
        return name;
    }

    private static String clean(String value, int max) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String v = value.strip();
        if (v.length() > max) {
            throw new IllegalArgumentException("Texto demasiado longo (máximo " + max + " caracteres).");
        }
        return v;
    }
}