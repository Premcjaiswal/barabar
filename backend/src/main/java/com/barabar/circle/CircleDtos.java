package com.barabar.circle;

import com.barabar.member.CircleMember;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

/** Request and response bodies for circles and members (docs/API_SPECIFICATION.md sections 1.6, 4 and 5). */
public final class CircleDtos {

    private CircleDtos() {
    }

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }

    public record CreateCircleRequest(
            @NotBlank(message = "Give the circle a name.") @Size(max = 60, message = "Use 60 characters or fewer.")
                    String name,
            @Size(max = 200, message = "Use 200 characters or fewer.") String description,
            @NotBlank(message = "Choose an icon.") String icon) {

        public CreateCircleRequest {
            name = trim(name);
            description = trim(description);
        }
    }

    /** Fields left out (null) are not changed. An empty description clears it. */
    public record UpdateCircleRequest(
            @Size(min = 1, max = 60, message = "Use between 1 and 60 characters.") String name,
            @Size(max = 200, message = "Use 200 characters or fewer.") String description,
            String icon,
            Boolean simplifyDebts,
            @NotNull(message = "Send the version you loaded.") Integer version) {

        public UpdateCircleRequest {
            name = trim(name);
            description = trim(description);
        }
    }

    public record DeleteCircleRequest(@NotNull(message = "Type the circle's name to confirm.") String confirmName) {
    }

    public record AddMemberRequest(
            @NotBlank(message = "Enter their name.") @Size(max = 80, message = "Use 80 characters or fewer.")
                    String displayName) {

        public AddMemberRequest {
            displayName = trim(displayName);
        }
    }

    public record UpdateMemberRequest(
            @Size(min = 1, max = 80, message = "Use between 1 and 80 characters.") String displayName,
            CircleMember.Role role) {

        public UpdateMemberRequest {
            displayName = trim(displayName);
        }
    }

    public record MemberBrief(long id, String displayName) {
    }

    /** One member as other members see them. Email addresses are never included. */
    public record MemberResponse(
            long id,
            String displayName,
            CircleMember.Role role,
            CircleMember.Status status,
            boolean hasAccount,
            boolean accountDeleted,
            boolean isYou,
            boolean invitePending,
            Instant joinedAt) {

        /** @param accountDeleted the person behind this row has deleted their account */
        public static MemberResponse from(
                CircleMember member, long callerUserId, boolean invitePending, boolean accountDeleted) {
            return new MemberResponse(
                    member.getId(),
                    member.getDisplayName(),
                    member.getRole(),
                    member.getStatus(),
                    member.hasAccount() && !accountDeleted,
                    accountDeleted,
                    member.hasAccount() && member.getUserId() == callerUserId,
                    invitePending,
                    member.getJoinedAt());
        }
    }

    public record CircleSummary(
            long id,
            String name,
            String description,
            String icon,
            String currency,
            boolean simplifyDebts,
            int memberCount,
            List<MemberBrief> members,
            long yourNetMinor,
            CircleMember.Role yourRole,
            int version) {
    }

    /** A circle with its full member list, departed members included (flagged by status). */
    public record CircleDetail(
            long id,
            String name,
            String description,
            String icon,
            String currency,
            boolean simplifyDebts,
            int memberCount,
            List<MemberResponse> members,
            long yourNetMinor,
            CircleMember.Role yourRole,
            long yourMemberId,
            int version) {
    }

    public record ItemsResponse<T>(List<T> items) {
    }
}
