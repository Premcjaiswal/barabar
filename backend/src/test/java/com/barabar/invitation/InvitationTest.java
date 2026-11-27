package com.barabar.invitation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barabar.security.SecureTokens;
import com.barabar.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** Invite links: creating, previewing, accepting, expiring and revoking. */
class InvitationTest extends IntegrationTest {

    @Autowired
    @org.springframework.beans.factory.annotation.Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    private Signed asha;
    private Signed rohit;
    private long circle;
    private long placeholder;

    @BeforeEach
    void setUp() throws Exception {
        asha = register("Asha Rao", "asha@example.com");
        rohit = register("Rohit Verma", "rohit@example.com");
        circle = createCircle(asha, "Goa 2026");
        placeholder = addPerson(asha, circle, "Rohit");
    }

    private org.springframework.test.web.servlet.ResultActions preview(String token) throws Exception {
        return mvc.perform(postJson("/api/v1/invitations/preview", json("{'token':'%s'}", token)));
    }

    private org.springframework.test.web.servlet.ResultActions accept(Signed who, String token) throws Exception {
        return as(who, postJson("/api/v1/invitations/accept", json("{'token':'%s'}", token)));
    }

    @Test
    void creatingReturnsALinkWithTheTokenInTheFragmentAndStoresOnlyItsHash() throws Exception {
        String body = as(asha, post("/api/v1/circles/" + circle + "/members/" + placeholder + "/invitation"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.expiresAt").value("2026-12-02T10:00:00Z"))
                .andReturn().getResponse().getContentAsString();
        String url = JsonPath.read(body, "$.inviteUrl");
        assertThat(url).startsWith("http://localhost:5173/join#t=");
        String token = url.substring(url.indexOf("#t=") + 3);

        String stored = jdbc.queryForObject("SELECT token_hash FROM invitations", String.class);
        assertThat(stored).isEqualTo(SecureTokens.hash(token)).isNotEqualTo(token);
        as(asha, get("/api/v1/circles/" + circle + "/members"))
                .andExpect(jsonPath("$.items[1].invitePending").value(true));
    }

    @Test
    void theTokenNeverTravelsInARequestPath() {
        // No route under /invitations has a path variable: the token can only be sent in a body.
        assertThat(mappings.getHandlerMethods().keySet().stream()
                        .flatMap(info -> info.getPatternValues().stream())
                        .filter(pattern -> pattern.contains("/invitations")))
                .containsExactlyInAnyOrder("/api/v1/invitations/preview", "/api/v1/invitations/accept");
    }

    @Test
    void anyoneWithTheLinkCanPreviewItWithoutSigningIn() throws Exception {
        String token = inviteToken(asha, circle, placeholder);
        preview(token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.circleName").value("Goa 2026"))
                .andExpect(jsonPath("$.invitedName").value("Rohit"))
                .andExpect(jsonPath("$.invitedBy").value("Asha Rao"))
                .andExpect(jsonPath("$.memberCount").value(2));
        preview("not-a-real-token").andExpect(status().isGone()).andExpect(jsonPath("$.code").value("INVITATION_UNUSABLE"));
    }

    @Test
    void acceptingClaimsThePlaceholderSoItsHistoryBecomesTheirs() throws Exception {
        String token = inviteToken(asha, circle, placeholder);

        accept(rohit, token).andExpect(status().isOk()).andExpect(jsonPath("$.circleId").value(circle));

        as(rohit, get("/api/v1/circles/" + circle))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.yourRole").value("MEMBER"))
                .andExpect(jsonPath("$.yourMemberId").value(placeholder))
                .andExpect(jsonPath("$.memberCount").value(2))
                .andExpect(jsonPath("$.members[1].id").value(placeholder))
                .andExpect(jsonPath("$.members[1].isYou").value(true))
                .andExpect(jsonPath("$.members[1].hasAccount").value(true))
                .andExpect(jsonPath("$.members[1].invitePending").value(false));
        assertThat(jdbc.queryForObject(
                        "SELECT COUNT(*) FROM activity_logs WHERE circle_id = ? AND type = 'MEMBER_JOINED'",
                        Integer.class, circle))
                .isEqualTo(1);
    }

    @Test
    void aLinkWorksExactlyOnce() throws Exception {
        String token = inviteToken(asha, circle, placeholder);
        accept(rohit, token).andExpect(status().isOk());

        Signed kabir = register("Kabir", "kabir@example.com");
        accept(kabir, token).andExpect(status().isGone()).andExpect(jsonPath("$.code").value("INVITATION_UNUSABLE"));
        preview(token).andExpect(status().isGone());
        as(kabir, get("/api/v1/circles/" + circle)).andExpect(status().isNotFound());
    }

    @Test
    void aLinkExpiresAfterSevenDays() throws Exception {
        String token = inviteToken(asha, circle, placeholder);
        clock.advance(Duration.ofDays(7).minusSeconds(1));
        preview(token).andExpect(status().isOk());
        clock.advance(Duration.ofSeconds(2));
        preview(token).andExpect(status().isGone());
        // A week has passed, so everyone's 15-minute access token has expired too: sign in again.
        accept(login("rohit@example.com", PASSWORD), token).andExpect(status().isGone());
        as(login("asha@example.com", PASSWORD), get("/api/v1/circles/" + circle + "/members"))
                .andExpect(jsonPath("$.items[1].invitePending").value(false));
    }

    @Test
    void aRevokedLinkStopsWorking() throws Exception {
        String token = inviteToken(asha, circle, placeholder);
        as(asha, delete("/api/v1/circles/" + circle + "/members/" + placeholder + "/invitation"))
                .andExpect(status().isNoContent());
        accept(rohit, token).andExpect(status().isGone());
    }

    @Test
    void makingANewLinkReplacesTheOldOne() throws Exception {
        String first = inviteToken(asha, circle, placeholder);
        String second = inviteToken(asha, circle, placeholder);
        assertThat(second).isNotEqualTo(first);

        accept(rohit, first).andExpect(status().isGone());
        accept(rohit, second).andExpect(status().isOk());
    }

    @Test
    void someoneAlreadyInTheCircleCannotClaimASecondSpot() throws Exception {
        String token = inviteToken(asha, circle, placeholder);
        accept(asha, token).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_MEMBER"));
        // The refused attempt did not use up the link.
        accept(rohit, token).andExpect(status().isOk());
    }

    @Test
    void aLinkCannotBeMadeForSomeoneWhoHasAlreadyJoined() throws Exception {
        accept(rohit, inviteToken(asha, circle, placeholder));
        as(asha, post("/api/v1/circles/" + circle + "/members/" + placeholder + "/invitation"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void anyMemberNotOnlyAnAdminCanCreateALink() throws Exception {
        accept(rohit, inviteToken(asha, circle, placeholder));
        long meera = addPerson(rohit, circle, "Meera");
        assertThat(inviteToken(rohit, circle, meera)).isNotBlank();
    }

    @Test
    void theLinkDiesWithItsCircleOrItsPlaceholder() throws Exception {
        String token = inviteToken(asha, circle, placeholder);
        as(asha, delete("/api/v1/circles/" + circle)
                        .contentType("application/json")
                        .content(json("{'confirmName':'Goa 2026'}")))
                .andExpect(status().isNoContent());
        preview(token).andExpect(status().isGone());
        accept(rohit, token).andExpect(status().isGone());
    }

    @Test
    void someoneWhoLeftCanComeBackThroughANewLinkAndGetsTheirOldSpot() throws Exception {
        accept(rohit, inviteToken(asha, circle, placeholder));
        as(rohit, delete("/api/v1/circles/" + circle + "/members/" + placeholder)).andExpect(status().isNoContent());
        as(rohit, get("/api/v1/circles/" + circle)).andExpect(status().isNotFound());

        long again = addPerson(asha, circle, "Rohit again");
        accept(rohit, inviteToken(asha, circle, again)).andExpect(status().isOk());

        as(rohit, get("/api/v1/circles/" + circle))
                .andExpect(status().isOk())
                // Their original member row is active again; the empty placeholder is gone.
                .andExpect(jsonPath("$.yourMemberId").value(placeholder))
                .andExpect(jsonPath("$.memberCount").value(2))
                .andExpect(jsonPath("$.members.length()").value(2));
    }

    @Test
    void acceptingIsRateLimitedPerUser() throws Exception {
        for (int i = 0; i < 20; i++) {
            accept(rohit, "wrong-" + i).andExpect(status().isGone());
        }
        accept(rohit, "wrong-again").andExpect(status().isTooManyRequests());
    }

    @Test
    void theDatabaseItselfRefusesAnInvitationThatMixesTwoCircles() throws Exception {
        long otherCircle = createCircle(rohit, "Other");
        long ashaMember = jdbc.queryForObject(
                "SELECT id FROM circle_members WHERE circle_id = ? AND user_id = ?", Long.class, circle, asha.userId());

        // The invited member belongs to `circle`, but the row claims `otherCircle`.
        assertThatThrownBy(() -> jdbc.update(
                        "INSERT INTO invitations (circle_id, member_id, token_hash, created_by_member_id,"
                                + " expires_at, created_at) VALUES (?, ?, ?, ?, NOW(6), NOW(6))",
                        otherCircle, placeholder, "a".repeat(64), ashaMember))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM invitations", Integer.class)).isZero();
    }
}
