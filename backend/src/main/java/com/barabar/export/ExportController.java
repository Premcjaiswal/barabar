package com.barabar.export;

import com.barabar.config.ClockConfig;
import com.barabar.security.AuthUser;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The caller's data as a CSV file (docs/API_SPECIFICATION.md section 11): one row for each
 * person's share of each expense, and one row for each settlement, in every circle the
 * caller is in. Rows are written to the response as they are read, so the file is never
 * held in memory whole.
 */
@RestController
public class ExportController {

    static final String HEADER =
            "type,circle,date,description,category,paid_by,amount_minor,member,share_minor,split_type,note,recorded_at";

    /** Only circles the caller is an active member of, and not deleted ones; deleted expenses are left out. */
    private static final String EXPENSE_ROWS = """
            SELECT c.name AS circle, e.expense_date AS on_date, e.description, e.category, payer.display_name AS paid_by,
                   e.amount_minor, sharer.display_name AS member, s.share_minor, e.split_type, e.note, e.created_at
            FROM expenses e
            JOIN circles c ON c.id = e.circle_id
            JOIN circle_members you ON you.circle_id = c.id AND you.user_id = ? AND you.status = 'ACTIVE'
            JOIN circle_members payer ON payer.id = e.paid_by_member_id
            JOIN expense_splits s ON s.expense_id = e.id
            JOIN circle_members sharer ON sharer.id = s.member_id
            WHERE c.deleted_at IS NULL AND e.deleted_at IS NULL
            ORDER BY c.id, e.expense_date, e.id, s.id
            """;

    private static final String SETTLEMENT_ROWS = """
            SELECT c.name AS circle, t.settled_on AS on_date, payer.display_name AS paid_by, t.amount_minor,
                   receiver.display_name AS member, t.note, t.created_at
            FROM settlements t
            JOIN circles c ON c.id = t.circle_id
            JOIN circle_members you ON you.circle_id = c.id AND you.user_id = ? AND you.status = 'ACTIVE'
            JOIN circle_members payer ON payer.id = t.from_member_id
            JOIN circle_members receiver ON receiver.id = t.to_member_id
            WHERE c.deleted_at IS NULL AND t.deleted_at IS NULL
            ORDER BY c.id, t.settled_on, t.id
            """;

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public ExportController(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @GetMapping("/api/v1/me/export.csv")
    @Transactional(readOnly = true)
    public void export(@AuthenticationPrincipal AuthUser caller, HttpServletResponse response) throws IOException {
        LocalDate today = LocalDate.now(clock.withZone(ClockConfig.BUSINESS_ZONE));
        response.setContentType("text/csv; charset=UTF-8");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"barabar-export-" + today + ".csv\"");
        // Personal data: nothing between the server and the browser should keep a copy.
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());

        Writer out = response.getWriter();
        // The byte-order mark tells Excel the file is UTF-8, so the rupee sign and non-Latin names survive.
        out.write('﻿');
        out.write(Csv.line(HEADER));
        jdbc.query(EXPENSE_ROWS, row -> {
            write(out, Csv.line(
                    "EXPENSE",
                    Csv.text(row.getString("circle")),
                    row.getString("on_date"),
                    Csv.text(row.getString("description")),
                    row.getString("category"),
                    Csv.text(row.getString("paid_by")),
                    Long.toString(row.getLong("amount_minor")),
                    Csv.text(row.getString("member")),
                    Long.toString(row.getLong("share_minor")),
                    row.getString("split_type"),
                    Csv.text(row.getString("note")),
                    recordedAt(row)));
        }, caller.id());
        jdbc.query(SETTLEMENT_ROWS, row -> {
            String amount = Long.toString(row.getLong("amount_minor"));
            write(out, Csv.line(
                    "SETTLEMENT",
                    Csv.text(row.getString("circle")),
                    row.getString("on_date"),
                    "",
                    "",
                    Csv.text(row.getString("paid_by")),
                    amount,
                    Csv.text(row.getString("member")),
                    amount,
                    "",
                    Csv.text(row.getString("note")),
                    recordedAt(row)));
        }, caller.id());
        out.flush();
    }

    /** Stored in UTC; written as an ISO instant. */
    private static String recordedAt(ResultSet row) throws SQLException {
        return row.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC).toString();
    }

    private static void write(Writer out, String line) {
        try {
            out.write(line);
        } catch (IOException e) {
            // The browser went away mid-download; stop reading rows.
            throw new java.io.UncheckedIOException(e);
        }
    }
}
