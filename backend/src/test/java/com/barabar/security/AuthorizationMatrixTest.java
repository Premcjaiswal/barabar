package com.barabar.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.barabar.support.IntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * The whole authorisation matrix in one place: every route the application has, tried by
 * every kind of caller who must be turned away.
 *
 * The list of routes is checked against the application's own routing table, so a new
 * endpoint cannot be added without deciding here who may call it.
 */
class AuthorizationMatrixTest extends IntegrationTest {

    /** Words that appear only in the circle the outsiders must learn nothing about. */
    private static final List<String> SECRETS = List.of("Zanzibar", "Quokka", "Yuvraj", "Xylophone");

    private enum Who {
        /** No sign-in needed. */
        PUBLIC,
        /** Any signed-in account; the route touches only the caller's own things. */
        SIGNED_IN,
        /** An active member of the circle in the path. */
        MEMBER,
        /** As MEMBER, and what the request does is reserved to an admin or to the creator of the thing. */
        ADMIN_OR_OWNER
    }

    private record Route(String method, String pattern, Who who, String body) {

        String key() {
            return method + " " + pattern;
        }
    }

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    private Signed admin;
    private Signed member;
    private Signed outsider;
    private Signed former;
    private long circle;
    private long outsiderCircle;
    private Map<String, Long> ids;
    private Map<String, Long> outsiderIds;
    private List<Route> routes;

    @BeforeEach
    void world() throws Exception {
        admin = register("Asha Rao", "asha@example.com");
        member = register("Rohit Shah", "rohit@example.com");
        outsider = register("Zoya Khan", "zoya@example.com");
        former = register("Kabir Das", "kabir@example.com");

        circle = createCircle(admin, "Zanzibar trip");
        long adminM = memberOf(circle, admin);
        long memberM = join(admin, circle, member, "Rohit");
        long formerM = join(admin, circle, former, "Kabir");
        as(former, request(HttpMethod.DELETE, "/api/v1/circles/" + circle + "/members/" + formerM));
        long placeholder = addPerson(admin, circle, "Yuvraj");
        inviteToken(admin, circle, placeholder);

        String base = "/api/v1/circles/" + circle;
        long expense = idOf(as(admin, keyed(postJson(base + "/expenses", expenseBody(adminM, memberM, 0))))
                .andReturn());
        // Recorded by the admin between two other people, so the plain member is neither a
        // party to it nor its creator.
        long settlement = idOf(as(admin, keyed(postJson(base + "/settlements", settlementBody(placeholder, adminM))))
                .andReturn());
        long recurring = idOf(as(admin, postJson(base + "/recurring", recurringBody(adminM, memberM, 0))).andReturn());
        ids = Map.of(
                "circleId", circle, "memberId", placeholder, "expenseId", expense,
                "settlementId", settlement, "recurringId", recurring, "adminM", adminM, "memberM", memberM);

        // The outsider has a circle of their own, with one of everything, to test ids crossing over.
        outsiderCircle = createCircle(outsider, "Home");
        long zoyaM = memberOf(outsiderCircle, outsider);
        long flatmate = addPerson(outsider, outsiderCircle, "Flatmate");
        outsiderIds = Map.of("adminM", zoyaM, "memberM", flatmate);

        routes = routes();
    }

    private long memberOf(long circleId, Signed who) {
        return jdbc.queryForObject(
                "SELECT id FROM circle_members WHERE circle_id = ? AND user_id = ?", Long.class, circleId, who.userId());
    }

    private static MockHttpServletRequestBuilder keyed(MockHttpServletRequestBuilder request) {
        return request.header("Idempotency-Key", UUID.randomUUID().toString());
    }

    private static String expenseBody(long payer, long other, int version) {
        return json(
                "{'description':'Quokka dinner','amountMinor':90000,'paidByMemberId':%d,'category':'FOOD',"
                        + "'expenseDate':'2026-11-25','splitType':'EQUAL',"
                        + "'participants':[{'memberId':%d},{'memberId':%d}],'version':%d}",
                payer, payer, other, version);
    }

    private static String settlementBody(long from, long to) {
        return json("{'fromMemberId':%d,'toMemberId':%d,'amountMinor':1000,'settledOn':'2026-11-25'}", from, to);
    }

    private static String recurringBody(long payer, long other, int version) {
        return json(
                "{'description':'Xylophone lessons','amountMinor':50000,'paidByMemberId':%d,'category':'OTHER',"
                        + "'splitType':'EQUAL','participants':[{'memberId':%d},{'memberId':%d}],"
                        + "'frequency':'MONTHLY','startDate':'2026-11-25','version':%d}",
                payer, payer, other, version);
    }

    /** Every route, with who may call it and a body that would be accepted from the right caller. */
    private List<Route> routes() {
        long a = ids.get("adminM");
        long m = ids.get("memberM");
        String c = "/api/v1/circles/{circleId}";
        List<Route> all = new ArrayList<>();
        // Public
        all.add(new Route("POST", "/api/v1/auth/register", Who.PUBLIC, null));
        all.add(new Route("POST", "/api/v1/auth/login", Who.PUBLIC, null));
        all.add(new Route("POST", "/api/v1/auth/google", Who.PUBLIC, null));
        all.add(new Route("POST", "/api/v1/auth/refresh", Who.PUBLIC, null));
        all.add(new Route("POST", "/api/v1/auth/logout", Who.PUBLIC, null));
        all.add(new Route("POST", "/api/v1/auth/verify-email", Who.PUBLIC, null));
        all.add(new Route("POST", "/api/v1/auth/forgot-password", Who.PUBLIC, null));
        all.add(new Route("POST", "/api/v1/auth/reset-password", Who.PUBLIC, null));
        all.add(new Route("POST", "/api/v1/invitations/preview", Who.PUBLIC, null));
        all.add(new Route("GET", "/api/v1/config", Who.PUBLIC, null));
        // The caller's own things
        all.add(new Route("POST", "/api/v1/auth/resend-verification", Who.SIGNED_IN, null));
        all.add(new Route("POST", "/api/v1/invitations/accept", Who.SIGNED_IN, "{\"token\":\"x\"}"));
        all.add(new Route("GET", "/api/v1/me", Who.SIGNED_IN, null));
        all.add(new Route("PATCH", "/api/v1/me", Who.SIGNED_IN, "{}"));
        all.add(new Route("POST", "/api/v1/me/password", Who.SIGNED_IN, "{}"));
        all.add(new Route("GET", "/api/v1/me/deletion-preview", Who.SIGNED_IN, null));
        all.add(new Route("DELETE", "/api/v1/me", Who.SIGNED_IN, "{}"));
        all.add(new Route("GET", "/api/v1/me/export.csv", Who.SIGNED_IN, null));
        all.add(new Route("GET", "/api/v1/circles", Who.SIGNED_IN, null));
        all.add(new Route("POST", "/api/v1/circles", Who.SIGNED_IN, "{}"));
        all.add(new Route("GET", "/api/v1/expenses", Who.SIGNED_IN, null));
        all.add(new Route("GET", "/api/v1/activity", Who.SIGNED_IN, null));
        all.add(new Route("GET", "/api/v1/overview", Who.SIGNED_IN, null));
        all.add(new Route("GET", "/api/v1/insights", Who.SIGNED_IN, null));
        // One circle
        all.add(new Route("GET", c, Who.MEMBER, null));
        all.add(new Route("PATCH", c, Who.ADMIN_OR_OWNER, "{\"name\":\"Renamed\",\"version\":0}"));
        all.add(new Route("DELETE", c, Who.ADMIN_OR_OWNER, "{\"confirmName\":\"Zanzibar trip\"}"));
        all.add(new Route("GET", c + "/members", Who.MEMBER, null));
        all.add(new Route("POST", c + "/members", Who.MEMBER, "{\"displayName\":\"Someone new\"}"));
        all.add(new Route("PATCH", c + "/members/{memberId}", Who.ADMIN_OR_OWNER, "{\"displayName\":\"Renamed\"}"));
        all.add(new Route("DELETE", c + "/members/{memberId}", Who.ADMIN_OR_OWNER, null));
        all.add(new Route("POST", c + "/members/{memberId}/invitation", Who.MEMBER, null));
        all.add(new Route("DELETE", c + "/members/{memberId}/invitation", Who.MEMBER, null));
        all.add(new Route("GET", c + "/balances", Who.MEMBER, null));
        all.add(new Route("GET", c + "/activity", Who.MEMBER, null));
        all.add(new Route("GET", c + "/expenses", Who.MEMBER, null));
        all.add(new Route("POST", c + "/expenses", Who.MEMBER, expenseBody(a, m, 0)));
        all.add(new Route("GET", c + "/expenses/{expenseId}", Who.MEMBER, null));
        all.add(new Route("PUT", c + "/expenses/{expenseId}", Who.ADMIN_OR_OWNER, expenseBody(a, m, 0)));
        all.add(new Route("DELETE", c + "/expenses/{expenseId}", Who.ADMIN_OR_OWNER, null));
        all.add(new Route("POST", c + "/expenses/{expenseId}/restore", Who.ADMIN_OR_OWNER, null));
        all.add(new Route("GET", c + "/settlements", Who.MEMBER, null));
        all.add(new Route("POST", c + "/settlements", Who.ADMIN_OR_OWNER, settlementBody(ids.get("memberId"), a)));
        all.add(new Route("DELETE", c + "/settlements/{settlementId}", Who.ADMIN_OR_OWNER, null));
        all.add(new Route("POST", c + "/settlements/{settlementId}/restore", Who.ADMIN_OR_OWNER, null));
        all.add(new Route("GET", c + "/recurring", Who.MEMBER, null));
        all.add(new Route("POST", c + "/recurring", Who.MEMBER, recurringBody(a, m, 0)));
        all.add(new Route("PUT", c + "/recurring/{recurringId}", Who.ADMIN_OR_OWNER, recurringBody(a, m, 0)));
        all.add(new Route("POST", c + "/recurring/{recurringId}/pause", Who.ADMIN_OR_OWNER, null));
        all.add(new Route("POST", c + "/recurring/{recurringId}/resume", Who.ADMIN_OR_OWNER, null));
        all.add(new Route("DELETE", c + "/recurring/{recurringId}", Who.ADMIN_OR_OWNER, null));
        return all;
    }

    private static String fill(String pattern, long circleId, Map<String, Long> from) {
        String path = pattern.replace("{circleId}", Long.toString(circleId));
        for (String name : List.of("memberId", "expenseId", "settlementId", "recurringId")) {
            path = path.replace("{" + name + "}", Long.toString(from.get(name)));
        }
        return path;
    }

    private MockHttpServletResponse call(Route route, String path, String authorization) throws Exception {
        MockHttpServletRequestBuilder request = request(HttpMethod.valueOf(route.method()), path);
        if (route.body() != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(route.body());
        }
        if (authorization != null) {
            request.header("Authorization", authorization);
        }
        request.header("Idempotency-Key", UUID.randomUUID().toString());
        return mvc.perform(request).andReturn().getResponse();
    }

    /** Everything stored about the secret circle, as text: unchanged text means nothing was written. */
    private String fingerprint() {
        StringBuilder all = new StringBuilder();
        for (String table : List.of(
                "circles", "circle_members", "invitations", "expenses", "expense_splits", "settlements",
                "recurring_expenses", "recurring_expense_splits", "activity_logs")) {
            String key = table.equals("circles") ? "id" : "circle_id";
            all.append(table).append(jdbc.queryForList("SELECT * FROM " + table + " WHERE " + key + " = ? ORDER BY id", circle));
        }
        return all.toString();
    }

    private static void assertRevealsNothing(Route route, MockHttpServletResponse response) throws Exception {
        String body = response.getContentAsString();
        for (String secret : SECRETS) {
            assertThat(body).as(route.key() + " response").doesNotContain(secret);
        }
    }

    @Test
    void everyRouteTheApplicationHasIsInTheMatrix() {
        Set<String> actual = new TreeSet<>();
        mappings.getHandlerMethods().forEach((info, handler) -> {
            if (!handler.getBeanType().getPackageName().startsWith("com.barabar")) {
                return;
            }
            for (var method : info.getMethodsCondition().getMethods()) {
                for (String pattern : info.getPatternValues()) {
                    actual.add(method.name() + " " + pattern);
                }
            }
        });
        Set<String> listed = new TreeSet<>();
        routes.forEach(route -> listed.add(route.key()));

        assertThat(listed).as("Decide who may call each new route, and add it to routes()").isEqualTo(actual);
    }

    @Test
    void withoutASignInEverythingButThePublicListIs401() throws Exception {
        String before = fingerprint();
        String forged = "Bearer " + admin.accessToken().substring(0, admin.accessToken().length() - 4) + "AAAA";
        for (Route route : routes) {
            if (route.who() == Who.PUBLIC) {
                continue;
            }
            String path = fill(route.pattern(), circle, ids);
            for (String authorization : new String[] {null, "Bearer not-a-token", forged, "Basic YXNoYTpwYXNz"}) {
                MockHttpServletResponse response = call(route, path, authorization);
                assertThat(response.getStatus()).as(route.key() + " with " + authorization).isEqualTo(401);
                assertRevealsNothing(route, response);
            }
        }
        assertThat(fingerprint()).isEqualTo(before);
    }

    @Test
    void someoneOutsideTheCircleGets404OnEveryCircleRoute() throws Exception {
        String before = fingerprint();
        for (Signed stranger : List.of(outsider, former)) {
            for (Route route : routes) {
                if (route.who() != Who.MEMBER && route.who() != Who.ADMIN_OR_OWNER) {
                    continue;
                }
                MockHttpServletResponse response = call(route, fill(route.pattern(), circle, ids), stranger.bearer());
                assertThat(response.getStatus()).as(route.key()).isEqualTo(404);
                assertThat(response.getContentAsString()).contains("NOT_FOUND");
                assertRevealsNothing(route, response);
            }
        }
        assertThat(fingerprint()).isEqualTo(before);
    }

    @Test
    void aCircleThatDoesNotExistLooksExactlyLikeOneYouAreNotIn() throws Exception {
        for (Route route : routes) {
            if (route.who() != Who.MEMBER && route.who() != Who.ADMIN_OR_OWNER) {
                continue;
            }
            MockHttpServletResponse real = call(route, fill(route.pattern(), circle, ids), outsider.bearer());
            MockHttpServletResponse missing = call(route, fill(route.pattern(), 999_999_999L, ids), outsider.bearer());
            assertThat(missing.getStatus()).as(route.key()).isEqualTo(real.getStatus());
            assertThat(strip(missing.getContentAsString())).as(route.key()).isEqualTo(strip(real.getContentAsString()));
        }
    }

    /** The parts of an error body that differ between any two requests. */
    private static String strip(String body) {
        return body.replaceAll("\"(requestId|instance|timestamp)\":\"[^\"]*\"", "");
    }

    @Test
    void idsFromAnotherCircleAreNotFoundUnderYourOwn() throws Exception {
        String before = fingerprint();
        // The outsider is the admin of their own circle, and names the other circle's things under it.
        for (Route route : routes) {
            boolean hasChild = route.pattern().matches(".*\\{(memberId|expenseId|settlementId|recurringId)}.*");
            if (!hasChild) {
                continue;
            }
            MockHttpServletResponse response = call(route, fill(route.pattern(), outsiderCircle, ids), outsider.bearer());
            assertThat(response.getStatus()).as(route.key()).isEqualTo(404);
            assertRevealsNothing(route, response);
        }
        // And names the other circle's members in bodies sent to their own circle.
        long a = ids.get("adminM");
        long m = ids.get("memberM");
        long own = outsiderIds.get("adminM");
        String base = "/api/v1/circles/" + outsiderCircle;
        for (String[] attempt : new String[][] {
            {base + "/expenses", expenseBody(a, own, 0)},
            {base + "/expenses", expenseBody(own, m, 0)},
            {base + "/settlements", settlementBody(a, own)},
            {base + "/settlements", settlementBody(own, m)},
            {base + "/recurring", recurringBody(a, own, 0)},
            {base + "/recurring", recurringBody(own, m, 0)},
        }) {
            MockHttpServletResponse response =
                    as(outsider, keyed(postJson(attempt[0], attempt[1]))).andReturn().getResponse();
            assertThat(response.getStatus()).as(attempt[0] + " " + attempt[1]).isEqualTo(400);
            assertThat(response.getContentAsString()).doesNotContain("Zanzibar", "Rohit", "Asha");
        }
        assertThat(fingerprint()).isEqualTo(before);
        assertThat(jdbc.queryForObject(
                        "SELECT (SELECT COUNT(*) FROM expenses WHERE circle_id = ?) + (SELECT COUNT(*) FROM settlements"
                                + " WHERE circle_id = ?) + (SELECT COUNT(*) FROM recurring_expenses WHERE circle_id = ?)",
                        Integer.class, outsiderCircle, outsiderCircle, outsiderCircle))
                .isZero();
    }

    @Test
    void aPlainMemberGets403OnWhatIsReservedToAnAdminOrTheCreator() throws Exception {
        String before = fingerprint();
        for (Route route : routes) {
            if (route.who() != Who.ADMIN_OR_OWNER) {
                continue;
            }
            // Deleted first by the admin, so that "restore" has something to be refused on.
            MockHttpServletResponse response = call(route, fill(route.pattern(), circle, ids), member.bearer());
            if (route.pattern().endsWith("/restore")) {
                // Nothing is deleted yet: a member learns only that there is nothing to restore.
                assertThat(response.getStatus()).as(route.key()).isIn(403, 404, 409);
            } else {
                assertThat(response.getStatus()).as(route.key()).isEqualTo(403);
                assertThat(response.getContentAsString()).contains("FORBIDDEN");
            }
        }
        // Changing someone's role is the other half of PATCH member.
        MockHttpServletResponse promote = as(member, request(HttpMethod.PATCH, "/api/v1/circles/" + circle + "/members/" + ids.get("memberM"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"ADMIN\"}"))
                .andReturn().getResponse();
        assertThat(promote.getStatus()).isEqualTo(403);
        assertThat(fingerprint()).isEqualTo(before);

        // With the things deleted by the admin, restoring them is refused to the member too.
        String base = "/api/v1/circles/" + circle;
        as(admin, request(HttpMethod.DELETE, base + "/expenses/" + ids.get("expenseId")));
        as(admin, request(HttpMethod.DELETE, base + "/settlements/" + ids.get("settlementId")));
        String deleted = fingerprint();
        assertThat(deleted).isNotEqualTo(before);
        for (String path : List.of(
                base + "/expenses/" + ids.get("expenseId") + "/restore",
                base + "/settlements/" + ids.get("settlementId") + "/restore")) {
            assertThat(as(member, request(HttpMethod.POST, path)).andReturn().getResponse().getStatus())
                    .as(path).isEqualTo(403);
        }
        assertThat(fingerprint()).isEqualTo(deleted);
    }

    @Test
    void theListsThatSpanCirclesShowAnOutsiderNothingOfIt() throws Exception {
        for (Signed stranger : List.of(outsider, former)) {
            for (Route route : routes) {
                if (route.who() != Who.SIGNED_IN || !route.method().equals("GET")) {
                    continue;
                }
                MockHttpServletResponse response = call(route, route.pattern(), stranger.bearer());
                assertThat(response.getStatus()).as(route.key()).isEqualTo(200);
                assertRevealsNothing(route, response);
            }
            MockHttpServletResponse search = as(stranger, request(HttpMethod.GET, "/api/v1/expenses").param("q", "Quokka"))
                    .andReturn().getResponse();
            assertThat(search.getContentAsString()).doesNotContain("Quokka dinner");
        }
        // The same lists do show it to a member, so the check above is not passing on empty responses.
        assertThat(as(member, request(HttpMethod.GET, "/api/v1/expenses")).andReturn().getResponse().getContentAsString())
                .contains("Quokka dinner");
        assertThat(as(member, request(HttpMethod.GET, "/api/v1/circles")).andReturn().getResponse().getContentAsString())
                .contains("Zanzibar");
    }

    @Test
    void nobodysEmailAddressIsEverSentToAnotherMember() throws Exception {
        for (Route route : routes) {
            if (!route.method().equals("GET") || route.who() == Who.PUBLIC) {
                continue;
            }
            if (route.pattern().startsWith("/api/v1/me")) {
                continue;
            }
            String body = call(route, fill(route.pattern(), circle, ids), member.bearer()).getContentAsString();
            assertThat(body).as(route.key()).doesNotContain("asha@example.com", "kabir@example.com", "@example.com");
        }
    }
}
