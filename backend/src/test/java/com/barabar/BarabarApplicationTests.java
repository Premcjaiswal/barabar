package com.barabar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barabar.support.IntegrationTest;
import java.sql.Connection;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** The whole application starts against real MySQL: Flyway migrates and JPA validates the schema. */
class BarabarApplicationTests extends IntegrationTest {

    @Autowired
    private DataSource dataSource;

    @Test
    void contextLoadsAndTheDatabaseIsReachable() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            assertThat(connection.isValid(2)).isTrue();
            assertThat(connection.getMetaData().getDatabaseProductName()).isEqualTo("MySQL");
        }
    }

    @Test
    void migrationsCreatedTheAuthTables() {
        Integer tables = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE()"
                        + " AND table_name IN ('users', 'refresh_tokens', 'auth_tokens')",
                Integer.class);
        assertThat(tables).isEqualTo(3);
    }

    @Test
    void healthIsPublicAndShowsNoDetails() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
    }

    @Test
    void everythingElseIsClosedToAnonymousCallers() throws Exception {
        for (String path : new String[] {"/api/v1/me", "/api/v1/circles", "/api/v1/anything", "/actuator/env", "/"}) {
            mvc.perform(get(path))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        }
    }
}
