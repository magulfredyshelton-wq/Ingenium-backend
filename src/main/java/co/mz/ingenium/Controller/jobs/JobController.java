package co.mz.ingenium.Controller.jobs;

import co.mz.ingenium.dto.jobs.JobDTO;
import co.mz.ingenium.dto.jobs.JobFitDTO;
import co.mz.ingenium.entity.UserEntity.User;
import co.mz.ingenium.service.jobs.JobFitService;
import co.mz.ingenium.service.jobs.JobService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/jobs")
public class JobController {

    private final JobService service;
    private final JobFitService fit;

    public JobController(JobService service, JobFitService fit) {
        this.service = service;
        this.fit = fit;
    }

    /** minFit: só vagas com compatibilidade >= minFit (0 = todas as do meu tipo). */
    @GetMapping
    public List<JobDTO> search(
            @AuthenticationPrincipal User user,
            @RequestParam(defaultValue = "") String query,
            @RequestParam(defaultValue = "0") int minFit,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return service.search(user.getId(), query, minFit, page, size);
    }

    /** Compatibilidade do estudante com a vaga (mostrada antes de se candidatar). */
    @GetMapping("/{postId}/fit")
    public JobFitDTO fit(@AuthenticationPrincipal User user, @PathVariable UUID postId) {
        return fit.evaluate(user.getId(), postId);
    }
}