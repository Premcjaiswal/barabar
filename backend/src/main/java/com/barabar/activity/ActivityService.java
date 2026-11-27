package com.barabar.activity;

import com.barabar.activity.ActivityLog.EntityType;
import com.barabar.activity.ActivityLog.Type;
import com.barabar.member.CircleMember;
import java.time.Clock;
import java.util.Map;
import java.util.StringJoiner;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes the activity timeline. It joins the caller's transaction (and insists on one), so
 * a change and its history entry are saved together or not at all.
 * Reading the timeline is done by ActivityFeedService in the feed package.
 */
@Service
public class ActivityService {

    private final ActivityLogRepository logs;
    private final Clock clock;

    public ActivityService(ActivityLogRepository logs, Clock clock) {
        this.logs = logs;
        this.clock = clock;
    }

    /**
     * @param actor   the member who did it, or null for something the system did
     * @param details a flat snapshot for display; values may be strings, numbers or booleans
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(
            long circleId, CircleMember actor, Type type, EntityType entityType, Long entityId, Map<String, ?> details) {
        logs.save(new ActivityLog(
                circleId, actor == null ? null : actor.getId(), type, entityType, entityId, toJson(details),
                clock.instant()));
    }

    /** Serialises a flat map. Small and dependency-free on purpose; the values are our own. */
    static String toJson(Map<String, ?> details) {
        StringJoiner json = new StringJoiner(",", "{", "}");
        details.forEach((key, value) -> json.add(quote(key) + ":" + literal(value)));
        return json.toString();
    }

    private static String literal(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof Number || value instanceof Boolean) {
            return value.toString();
        }
        return quote(value.toString());
    }

    private static String quote(String text) {
        StringBuilder out = new StringBuilder(text.length() + 2).append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.append('"').toString();
    }
}
