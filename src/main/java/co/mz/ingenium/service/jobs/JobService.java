package co.mz.ingenium.service.jobs;

import co.mz.ingenium.dto.jobs.JobDTO;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class JobService {

    private final NamedParameterJdbcTemplate jdbc;

    public JobService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /*
     * Estudantes: só vagas do tipo que procuram, com compatibilidade (mesma fórmula do
     * JobFitService), ordenadas pela compatibilidade e depois pelo prazo.
     * Empresas: todas as vagas abertas, sem compatibilidade.
     */
    private static final String SEARCH_SQL = """
            WITH me AS (
                SELECT u.id, s.course_id, s.seeking, (s.id IS NOT NULL) AS is_student
                FROM usuario u
                LEFT JOIN students s ON s.id = u.id
                WHERE u.id = CAST(:userId AS uuid)
            ),
            my_tags AS (
                SELECT ut.tag_id FROM user_tag ut WHERE ut.user_id = (SELECT id FROM me)
                UNION
                SELECT ct.tag_id FROM course_tag ct WHERE ct.course_id = (SELECT course_id FROM me)
            ),
            my_areas AS (
                SELECT t.tag_category_id FROM tag t JOIN my_tags mt ON mt.tag_id = t.id
                UNION
                SELECT utc.tag_category_id FROM user_tag_category utc
                WHERE utc.user_id = (SELECT id FROM me)
            ),
            job_fit AS (
                SELECT pt.post_id,
                       count(*) AS total,
                       count(*) FILTER (WHERE pt.tag_id IN (SELECT tag_id FROM my_tags)) AS common,
                       count(*) FILTER (WHERE pt.tag_id NOT IN (SELECT tag_id FROM my_tags)
                                          AND t.tag_category_id IN (SELECT tag_category_id FROM my_areas)) AS related
                FROM post_tag pt
                JOIN tag t ON t.id = pt.tag_id
                GROUP BY pt.post_id
            ),
            jobs AS (
                SELECT p.id AS post_id, p.created_at,
                       j.title, j.description, j.work_type, j.application_end,
                       c.id AS company_id, c.company_name,
                       (j.application_end - CURRENT_DATE) AS days_left,
                       EXISTS (SELECT 1 FROM application ap
                               WHERE ap.job_post_id = p.id
                                 AND ap.student_id = me.id) AS applied_by_me,
                       (SELECT COALESCE(string_agg(t2.name, ',' ORDER BY t2.name), '')
                        FROM post_tag pt2 JOIN tag t2 ON t2.id = pt2.tag_id
                        WHERE pt2.post_id = p.id) AS tag_names,
                       CASE WHEN NOT me.is_student THEN NULL
                            WHEN jf.total IS NULL THEN 50
                            ELSE round(100.0 * (jf.common + 0.4 * jf.related) / jf.total)::int
                       END AS fit
                FROM job j
                JOIN post p     ON p.id = j.post_id
                JOIN company c  ON c.id = j.company_id
                CROSS JOIN me
                LEFT JOIN job_fit jf ON jf.post_id = p.id
                WHERE p.deleted_at IS NULL
                  AND p.archived_at IS NULL
                  AND j.status = 'OPEN'
                  AND CURRENT_DATE BETWEEN j.application_start AND j.application_end
                  AND (NOT me.is_student
                       OR me.seeking IS NULL
                       OR me.seeking = 'BOTH'
                       OR j.work_type = 'BOTH'
                       OR j.work_type = me.seeking)
                  AND (:query = ''
                       OR lower(j.title) LIKE :likeQuery
                       OR lower(j.description) LIKE :likeQuery
                       OR lower(c.company_name) LIKE :likeQuery
                       OR EXISTS (SELECT 1 FROM post_tag pt3 JOIN tag t3 ON t3.id = pt3.tag_id
                                  WHERE pt3.post_id = p.id AND lower(t3.name) LIKE :likeQuery))
            )
            SELECT *
            FROM jobs
            WHERE fit IS NULL OR fit >= :minFit
            ORDER BY fit DESC NULLS LAST, application_end ASC, created_at DESC
            LIMIT :limit OFFSET :offset
            """;

    @Transactional(readOnly = true)
    public List<JobDTO> search(UUID userId, String query, int minFit, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 50);
        int safeMinFit = Math.min(Math.max(minFit, 0), 100);

        String term = query == null ? "" : query.trim().toLowerCase();

        return jdbc.query(
                SEARCH_SQL,
                Map.of(
                        "userId", userId.toString(),
                        "query", term,
                        "likeQuery", "%" + term + "%",
                        "minFit", safeMinFit,
                        "limit", safeSize,
                        "offset", safePage * safeSize
                ),
                (rs, rowNum) -> new JobDTO(
                        rs.getObject("post_id", UUID.class),
                        rs.getString("title"),
                        rs.getString("description"),
                        rs.getObject("company_id", UUID.class),
                        rs.getString("company_name"),
                        rs.getString("work_type"),
                        rs.getObject("application_end", LocalDate.class),
                        rs.getObject("days_left", Integer.class),
                        rs.getBoolean("applied_by_me"),
                        splitTags(rs.getString("tag_names")),
                        rs.getObject("fit", Integer.class)
                )
        );
    }

    private static List<String> splitTags(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        return List.of(value.split(","));
    }
}