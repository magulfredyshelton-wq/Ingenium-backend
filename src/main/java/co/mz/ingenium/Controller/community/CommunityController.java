package co.mz.ingenium.Controller.community;

import co.mz.ingenium.dto.community.CommunityDtos.Detail;
import co.mz.ingenium.dto.community.CommunityDtos.Member;
import co.mz.ingenium.dto.community.CommunityDtos.Page;
import co.mz.ingenium.dto.community.CommunityDtos.PostsPage;
import co.mz.ingenium.dto.community.CommunityDtos.RoleRequest;
import co.mz.ingenium.dto.community.CommunityDtos.SaveRequest;
import co.mz.ingenium.dto.community.CommunityDtos.Summary;
import co.mz.ingenium.entity.UserEntity.User;
import co.mz.ingenium.service.community.CommunityService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/communities")
public class CommunityController {

    private final CommunityService service;

    public CommunityController(CommunityService service) {
        this.service = service;
    }

    @GetMapping
    public Page<Summary> list(@AuthenticationPrincipal User me,
                              @RequestParam(defaultValue = "discover") String scope,
                              @RequestParam(defaultValue = "") String q,
                              @RequestParam(defaultValue = "0") int page) {
        return service.list(me.getId(), scope, q, page);
    }

    @PostMapping
    public Detail create(@AuthenticationPrincipal User me, @RequestBody @Valid SaveRequest body) {
        return service.create(me.getId(), body);
    }

    @GetMapping("/{id}")
    public Detail get(@AuthenticationPrincipal User me, @PathVariable UUID id) {
        return service.get(me.getId(), id);
    }

    @PutMapping("/{id}")
    public Detail update(@AuthenticationPrincipal User me, @PathVariable UUID id,
                         @RequestBody @Valid SaveRequest body) {
        return service.update(me.getId(), id, body);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal User me, @PathVariable UUID id) {
        service.delete(me.getId(), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/join")
    public ResponseEntity<Void> join(@AuthenticationPrincipal User me, @PathVariable UUID id) {
        service.join(me.getId(), id);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}/join")
    public ResponseEntity<Void> leave(@AuthenticationPrincipal User me, @PathVariable UUID id) {
        service.leave(me.getId(), id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/members")
    public Page<Member> members(@PathVariable UUID id,
                                @RequestParam(defaultValue = "") String q,
                                @RequestParam(defaultValue = "0") int page) {
        return service.members(id, q, page);
    }

    @PutMapping("/{id}/members/{userId}/role")
    public ResponseEntity<Void> role(@AuthenticationPrincipal User me, @PathVariable UUID id,
                                     @PathVariable UUID userId, @RequestBody RoleRequest body) {
        service.setRole(me.getId(), id, userId, body.role());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}/members/{userId}")
    public ResponseEntity<Void> remove(@AuthenticationPrincipal User me, @PathVariable UUID id,
                                       @PathVariable UUID userId) {
        service.removeMember(me.getId(), id, userId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/transfer/{userId}")
    public ResponseEntity<Void> transfer(@AuthenticationPrincipal User me, @PathVariable UUID id,
                                         @PathVariable UUID userId) {
        service.transfer(me.getId(), id, userId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/posts")
    public PostsPage posts(@AuthenticationPrincipal User me, @PathVariable UUID id,
                           @RequestParam(defaultValue = "0") int page) {
        return service.posts(me.getId(), id, page);
    }

    @DeleteMapping("/{id}/posts/{postId}")
    public ResponseEntity<Void> removePost(@AuthenticationPrincipal User me, @PathVariable UUID id,
                                           @PathVariable UUID postId) {
        service.removePost(me.getId(), id, postId);
        return ResponseEntity.noContent().build();
    }
}