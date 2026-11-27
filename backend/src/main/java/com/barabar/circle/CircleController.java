package com.barabar.circle;

import com.barabar.circle.CircleDtos.AddMemberRequest;
import com.barabar.circle.CircleDtos.CircleDetail;
import com.barabar.circle.CircleDtos.CircleSummary;
import com.barabar.circle.CircleDtos.CreateCircleRequest;
import com.barabar.circle.CircleDtos.DeleteCircleRequest;
import com.barabar.circle.CircleDtos.ItemsResponse;
import com.barabar.circle.CircleDtos.MemberResponse;
import com.barabar.circle.CircleDtos.UpdateCircleRequest;
import com.barabar.circle.CircleDtos.UpdateMemberRequest;
import com.barabar.invitation.InvitationService;
import com.barabar.invitation.InvitationService.CreatedInvitation;
import com.barabar.member.MemberService;
import com.barabar.security.AuthUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Circles and the people in them (docs/API_SPECIFICATION.md sections 4 and 5). */
@RestController
@RequestMapping("/api/v1/circles")
public class CircleController {

    private final CircleService circles;
    private final MemberService members;
    private final InvitationService invitations;

    public CircleController(CircleService circles, MemberService members, InvitationService invitations) {
        this.circles = circles;
        this.members = members;
        this.invitations = invitations;
    }

    @GetMapping
    public ItemsResponse<CircleSummary> list(@AuthenticationPrincipal AuthUser caller) {
        return new ItemsResponse<>(circles.listFor(caller.id()));
    }

    @PostMapping
    public ResponseEntity<CircleSummary> create(
            @AuthenticationPrincipal AuthUser caller, @Valid @RequestBody CreateCircleRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(circles.create(caller.id(), body));
    }

    @GetMapping("/{circleId}")
    public CircleDetail get(@AuthenticationPrincipal AuthUser caller, @PathVariable long circleId) {
        return circles.get(circleId, caller.id());
    }

    @PatchMapping("/{circleId}")
    public CircleDetail update(
            @AuthenticationPrincipal AuthUser caller,
            @PathVariable long circleId,
            @Valid @RequestBody UpdateCircleRequest body) {
        return circles.update(circleId, caller.id(), body);
    }

    @DeleteMapping("/{circleId}")
    public ResponseEntity<Void> delete(
            @AuthenticationPrincipal AuthUser caller,
            @PathVariable long circleId,
            @Valid @RequestBody DeleteCircleRequest body) {
        circles.delete(circleId, caller.id(), body.confirmName());
        return ResponseEntity.noContent().build();
    }

    // ---- Members ----

    @GetMapping("/{circleId}/members")
    public ItemsResponse<MemberResponse> members(@AuthenticationPrincipal AuthUser caller, @PathVariable long circleId) {
        return new ItemsResponse<>(members.list(circleId, caller.id()));
    }

    @PostMapping("/{circleId}/members")
    public ResponseEntity<MemberResponse> addMember(
            @AuthenticationPrincipal AuthUser caller,
            @PathVariable long circleId,
            @Valid @RequestBody AddMemberRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(members.addPlaceholder(circleId, caller.id(), body.displayName()));
    }

    @PatchMapping("/{circleId}/members/{memberId}")
    public MemberResponse updateMember(
            @AuthenticationPrincipal AuthUser caller,
            @PathVariable long circleId,
            @PathVariable long memberId,
            @Valid @RequestBody UpdateMemberRequest body) {
        return members.update(circleId, memberId, caller.id(), body);
    }

    @DeleteMapping("/{circleId}/members/{memberId}")
    public ResponseEntity<Void> removeMember(
            @AuthenticationPrincipal AuthUser caller, @PathVariable long circleId, @PathVariable long memberId) {
        members.remove(circleId, memberId, caller.id());
        return ResponseEntity.noContent().build();
    }

    // ---- Invite links for one member ----

    @PostMapping("/{circleId}/members/{memberId}/invitation")
    public ResponseEntity<CreatedInvitation> createInvitation(
            @AuthenticationPrincipal AuthUser caller, @PathVariable long circleId, @PathVariable long memberId) {
        return ResponseEntity.status(HttpStatus.CREATED)
                // The response contains the only copy of the link; it must not be cached anywhere.
                .header("Cache-Control", "no-store")
                .body(invitations.create(circleId, memberId, caller.id()));
    }

    @DeleteMapping("/{circleId}/members/{memberId}/invitation")
    public ResponseEntity<Void> revokeInvitation(
            @AuthenticationPrincipal AuthUser caller, @PathVariable long circleId, @PathVariable long memberId) {
        invitations.revoke(circleId, memberId, caller.id());
        return ResponseEntity.noContent().build();
    }
}
