package com.barabar.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barabar.auth.AuthController;
import com.barabar.security.RateLimiter;
import com.barabar.support.TestSupportConfig.MutableClock;
import com.barabar.support.TestSupportConfig.RecordingMailer;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Base for tests that run the whole application against a real MySQL 8.
 * Each test starts from empty tables, a fixed clock, an empty outbox and fresh rate limits.
 */
@SpringBootTest(properties = {
    "barabar.auth.bcrypt-strength=4",
    "barabar.mail.mode=log",
    "barabar.mail.async=false",
    "barabar.app-origin=http://localhost:5173",
})
@ActiveProfiles("dev")
@AutoConfigureMockMvc
@Import(TestSupportConfig.class)
@RequiresDatabase
public abstract class IntegrationTest {

    protected static final String ORIGIN = "http://localhost:5173";
    protected static final String PASSWORD = "correct horse battery";

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected MutableClock clock;

    @Autowired
    protected RecordingMailer mailer;

    @Autowired
    protected RateLimiter rateLimiter;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.register(registry);
    }

    @BeforeEach
    void resetWorld() {
        // Children before parents: member references are ON DELETE RESTRICT by design.
        jdbc.update("DELETE FROM activity_logs");
        jdbc.update("DELETE FROM settlements");
        jdbc.update("DELETE FROM expense_splits");
        jdbc.update("DELETE FROM expenses");
        jdbc.update("DELETE FROM recurring_expense_splits");
        jdbc.update("DELETE FROM recurring_expenses");
        jdbc.update("DELETE FROM expense_splits");
        jdbc.update("DELETE FROM expenses");
        jdbc.update("DELETE FROM invitations");
        jdbc.update("DELETE FROM circle_members");
        jdbc.update("DELETE FROM circles");
        jdbc.update("DELETE FROM auth_tokens");
        jdbc.update("DELETE FROM refresh_tokens");
        jdbc.update("DELETE FROM users");
        clock.reset();
        mailer.clear();
        rateLimiter.reset();
    }

    // ---- Helpers shared by the test classes ----

    protected static String json(String template, Object... args) {
        return template.formatted(args).replace('\'', '"');
    }

    protected MockHttpServletRequestBuilder postJson(String path, String body) {
        return post(path).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    /** A request to a cookie-reading endpoint, sent the way our web app sends it. */
    protected MockHttpServletRequestBuilder cookiePost(String path, String refreshToken) {
        MockHttpServletRequestBuilder request =
                post(path).header("X-Requested-With", "XMLHttpRequest").header("Origin", ORIGIN);
        return refreshToken == null ? request : request.cookie(new Cookie(AuthController.REFRESH_COOKIE, refreshToken));
    }

    /** What a sign-in gave us. */
    protected record Signed(String accessToken, String refreshToken, long userId) {

        public String bearer() {
            return "Bearer " + accessToken;
        }
    }

    protected Signed register(String name, String email) throws Exception {
        MvcResult result = mvc.perform(postJson(
                        "/api/v1/auth/register",
                        json("{'name':'%s','email':'%s','password':'%s'}", name, email, PASSWORD)))
                .andExpect(status().isCreated())
                .andReturn();
        return signed(result);
    }

    protected Signed login(String email, String password) throws Exception {
        MvcResult result = mvc.perform(postJson(
                        "/api/v1/auth/login", json("{'email':'%s','password':'%s'}", email, password)))
                .andExpect(status().isOk())
                .andReturn();
        return signed(result);
    }

    // ---- Circles ----

    /** Performs a request as a signed-in user. */
    protected org.springframework.test.web.servlet.ResultActions as(Signed who, MockHttpServletRequestBuilder request)
            throws Exception {
        return mvc.perform(request.header("Authorization", who.bearer()));
    }

    protected static long idOf(MvcResult result) throws Exception {
        Number id = JsonPath.read(result.getResponse().getContentAsString(), "$.id");
        return id.longValue();
    }

    protected long createCircle(Signed owner, String name) throws Exception {
        return idOf(as(owner, postJson("/api/v1/circles", json("{'name':'%s','icon':'sun'}", name)))
                .andExpect(status().isCreated())
                .andReturn());
    }

    /** Adds a placeholder member and returns its member id. */
    protected long addPerson(Signed by, long circleId, String name) throws Exception {
        return idOf(as(by, postJson("/api/v1/circles/" + circleId + "/members", json("{'displayName':'%s'}", name)))
                .andExpect(status().isCreated())
                .andReturn());
    }

    /** Creates an invite link for a placeholder and returns the raw token from it. */
    protected String inviteToken(Signed by, long circleId, long memberId) throws Exception {
        String body = as(by, post("/api/v1/circles/" + circleId + "/members/" + memberId + "/invitation"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String url = JsonPath.read(body, "$.inviteUrl");
        return url.substring(url.indexOf("#t=") + 3);
    }

    /** Adds a placeholder, invites it, and has the given user claim it. Returns the member id. */
    protected long join(Signed owner, long circleId, Signed joiner, String name) throws Exception {
        long memberId = addPerson(owner, circleId, name);
        String token = inviteToken(owner, circleId, memberId);
        as(joiner, postJson("/api/v1/invitations/accept", json("{'token':'%s'}", token))).andExpect(status().isOk());
        return memberId;
    }

    protected static Signed signed(MvcResult result) throws Exception {
        String body = result.getResponse().getContentAsString();
        Cookie cookie = result.getResponse().getCookie(AuthController.REFRESH_COOKIE);
        Number id = JsonPath.read(body, "$.user.id");
        return new Signed(JsonPath.read(body, "$.accessToken"), cookie == null ? null : cookie.getValue(), id.longValue());
    }

    // ---- Running requests at the same instant ----

    protected <T> List<T> inParallel(int copies, Callable<T> task) throws Exception {
        List<Callable<T>> tasks = new ArrayList<>();
        for (int i = 0; i < copies; i++) {
            tasks.add(task);
        }
        return inParallel(tasks);
    }

    protected <T> List<T> inParallel(List<Callable<T>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
