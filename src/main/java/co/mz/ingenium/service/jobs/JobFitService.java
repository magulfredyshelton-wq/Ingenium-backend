package co.mz.ingenium.service.jobs;

import co.mz.ingenium.dto.jobs.JobFitDTO;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Types;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Avalia se um estudante é compatível com uma vaga ANTES de se candidatar.
 * Regras (todas têm de passar):
 *  1. a vaga está aberta, não arquivada e dentro do prazo;
 *  2. o tipo (estágio/emprego) bate com o que o estudante procura;
 *  3. o perfil está minimamente completo ("Sobre mim" + pelo menos 3 tags);
 *  4. a compatibilidade de competências é >= MIN_SCORE.
 * Compatibilidade = (tags em comum + 0.4 × tags da mesma área) / tags pedidas pela vaga.
 * As "minhas tags" são as do perfil + as do curso.
 */
@Service
public class JobFitService {

    public static final int MIN_SCORE = 40;
    public static final int MIN_PROFILE_TAGS = 3;
    public static final int MIN_MESSAGE = 80;
    public static final int MAX_MESSAGE = 1000;
    private static final double SAME_AREA_WEIGHT = 0.4;
    private static final int SCORE_WITHOUT_TAGS = 50;

    private final NamedParameterJdbcTemplate jdbc;

    public JobFitService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private record JobRow(String workType, boolean open) {}
    private record StudentRow(String seeking, String bio, UUID courseId, long profileTags) {}
    private record TagRow(UUID id, String name, UUID categoryId) {}

    @Transactional(readOnly = true)
    public JobFitDTO evaluate(UUID studentId, UUID postId) {
        JobRow job = findJob(postId);
        StudentRow student = findStudent(studentId);

        List<String> issues = new ArrayList<>();

        if (!job.open()) {
            issues.add("Esta vaga já não aceita candidaturas.");
        }

        boolean workTypeOk = student.seeking() == null
                || "BOTH".equals(student.seeking())
                || "BOTH".equals(job.workType())
                || student.seeking().equals(job.workType());

        if (!workTypeOk) {
            issues.add("Esta vaga é de " + label(job.workType())
                    + " e o teu perfil indica que procuras " + label(student.seeking()) + ".");
        }

        if (student.bio() == null || student.bio().isBlank()) {
            issues.add("Preenche o «Sobre mim» no teu perfil.");
        }

        if (student.profileTags() < MIN_PROFILE_TAGS) {
            issues.add("Adiciona pelo menos " + MIN_PROFILE_TAGS + " tags (competências) ao teu perfil.");
        }

        // competências pedidas pela vaga
        List<TagRow> jobTags = jdbc.query("""
                SELECT t.id, t.name, t.tag_category_id
                FROM post_tag pt
                JOIN tag t ON t.id = pt.tag_id
                WHERE pt.post_id = :post
                ORDER BY t.name
                """, Map.of("post", postId),
                (rs, n) -> new TagRow(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getObject("tag_category_id", UUID.class)));

        MapSqlParameterSource me = new MapSqlParameterSource()
                .addValue("me", studentId)
                .addValue("course", student.courseId(), Types.OTHER);

        // as minhas tags = perfil + curso
        Set<UUID> myTags = new HashSet<>(jdbc.query("""
                SELECT tag_id FROM user_tag WHERE user_id = :me
                UNION
                SELECT tag_id FROM course_tag WHERE course_id = :course
                """, me,
                (rs, n) -> rs.getObject("tag_id", UUID.class)));

        // as minhas áreas = categorias das minhas tags + categorias que sigo
        Set<UUID> myAreas = new HashSet<>(jdbc.query("""
                SELECT t.tag_category_id
                FROM tag t
                WHERE t.id IN (SELECT tag_id FROM user_tag WHERE user_id = :me
                               UNION
                               SELECT tag_id FROM course_tag WHERE course_id = :course)
                UNION
                SELECT tag_category_id FROM user_tag_category WHERE user_id = :me
                """, me,
                (rs, n) -> rs.getObject("tag_category_id", UUID.class)));

        List<String> common = new ArrayList<>();
        List<String> related = new ArrayList<>();
        List<String> missing = new ArrayList<>();

        for (TagRow t : jobTags) {
            if (myTags.contains(t.id())) common.add(t.name());
            else if (myAreas.contains(t.categoryId())) related.add(t.name());
            else missing.add(t.name());
        }

        int score = jobTags.isEmpty()
                ? SCORE_WITHOUT_TAGS
                : (int) Math.round(100.0 * (common.size() + SAME_AREA_WEIGHT * related.size()) / jobTags.size());

        if (score < MIN_SCORE) {
            issues.add("A tua compatibilidade com esta vaga é de " + score
                    + "% (mínimo " + MIN_SCORE + "%). Faltam-te: " + String.join(", ", missing) + ".");
        }

        boolean alreadyApplied = Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM application
                               WHERE job_post_id = :post AND student_id = :me)
                """, Map.of("post", postId, "me", studentId), Boolean.class));

        return new JobFitDTO(postId, score, MIN_SCORE, workTypeOk, common, related, missing,
                issues, issues.isEmpty() && !alreadyApplied, alreadyApplied, MIN_MESSAGE, MAX_MESSAGE);
    }

    // ---------- auxiliares ----------

    private JobRow findJob(UUID postId) {
        List<JobRow> rows = jdbc.query("""
                SELECT j.work_type,
                       (j.status = 'OPEN'
                        AND p.archived_at IS NULL
                        AND CURRENT_DATE BETWEEN j.application_start AND j.application_end) AS open
                FROM job j
                JOIN post p ON p.id = j.post_id
                WHERE j.post_id = :post
                  AND p.deleted_at IS NULL
                """, Map.of("post", postId),
                (rs, n) -> new JobRow(rs.getString("work_type"), rs.getBoolean("open")));

        if (rows.isEmpty()) {
            throw new IllegalArgumentException("Vaga não encontrada.");
        }
        return rows.get(0);
    }

    private StudentRow findStudent(UUID studentId) {
        List<StudentRow> rows = jdbc.query("""
                SELECT s.seeking, u.bio, s.course_id,
                       (SELECT count(*) FROM user_tag ut WHERE ut.user_id = u.id) AS profile_tags
                FROM students s
                JOIN usuario u ON u.id = s.id
                WHERE s.id = :me
                """, Map.of("me", studentId),
                (rs, n) -> new StudentRow(
                        rs.getString("seeking"),
                        rs.getString("bio"),
                        rs.getObject("course_id", UUID.class),
                        rs.getLong("profile_tags")));

        if (rows.isEmpty()) {
            throw new IllegalArgumentException("Só estudantes se podem candidatar a vagas.");
        }
        return rows.get(0);
    }

    private static String label(String workType) {
        if (workType == null) return "qualquer tipo";
        return switch (workType) {
            case "INTERNSHIP" -> "estágio";
            case "JOB" -> "emprego";
            default -> "estágio ou emprego";
        };
    }
}