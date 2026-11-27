package com.barabar.activity.feed;

import com.barabar.activity.ActivityLog;
import com.barabar.activity.ActivityLog.EntityType;
import com.barabar.activity.ActivityLog.Type;
import com.barabar.activity.ActivityLogRepository;
import com.barabar.circle.Circle;
import com.barabar.circle.CircleAccess;
import com.barabar.circle.CircleAccess.Access;
import com.barabar.circle.CircleRepository;
import com.barabar.common.error.ApiException;
import com.barabar.member.CircleMember;
import com.barabar.member.CircleMemberRepository;
import com.fasterxml.jackson.annotation.JsonRawValue;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads the activity timeline, for one circle or across all of the caller's circles
 * (docs/API_SPECIFICATION.md section 9). Writing it is ActivityService's job.
 *
 * This lives in its own package because it needs to know about circles and the ledger,
 * which themselves write activity; keeping it apart keeps the dependencies one-way.
 */
@Service
public class ActivityFeedService {

    public record Actor(long id, String displayName, boolean isYou) {
    }

    public record Activity(
            long id,
            long circleId,
            String circleName,
            Type type,
            /** Null for something the system did. */
            Actor actor,
            EntityType entityType,
            Long entityId,
            /** The snapshot saved with the entry, passed through as the JSON object it already is. */
            @JsonRawValue String details,
            /** True on the newest "deleted" entry of an expense or settlement the caller may restore and that is still deleted. */
            boolean canRestore,
            Instant createdAt) {
    }

    public record ActivityPage(List<Activity> items, Long nextBefore) {
    }

    private static final int DEFAULT_LIMIT = 30;
    private static final int MAX_LIMIT = 100;

    private final ActivityLogRepository logs;
    private final CircleAccess access;
    private final CircleRepository circles;
    private final CircleMemberRepository members;
    private final NamedParameterJdbcTemplate jdbc;

    public ActivityFeedService(
            ActivityLogRepository logs,
            CircleAccess access,
            CircleRepository circles,
            CircleMemberRepository members,
            NamedParameterJdbcTemplate jdbc) {
        this.logs = logs;
        this.access = access;
        this.circles = circles;
        this.members = members;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public ActivityPage forCircle(long circleId, long userId, Long before, Integer limit) {
        Access a = access.require(circleId, userId);
        return page(Map.of(circleId, a.member()), Map.of(circleId, a.circle().getName()), before, limit);
    }

    /** Only circles the caller is an active member of, and not deleted ones, contribute. */
    @Transactional(readOnly = true)
    public ActivityPage forUser(long userId, Long before, Integer limit) {
        Map<Long, CircleMember> mine = members.findByUserIdAndStatus(userId, CircleMember.Status.ACTIVE).stream()
                .collect(Collectors.toMap(CircleMember::getCircleId, Function.identity()));
        Map<Long, String> names = circles.findByIdInAndDeletedAtIsNull(mine.keySet()).stream()
                .collect(Collectors.toMap(Circle::getId, Circle::getName));
        mine.keySet().retainAll(names.keySet());
        return page(mine, names, before, limit);
    }

    private ActivityPage page(Map<Long, CircleMember> you, Map<Long, String> circleNames, Long before, Integer limit) {
        if (before != null && before < 1) {
            throw ApiException.invalidField("before", "has an invalid value");
        }
        int size = limit == null ? DEFAULT_LIMIT : Math.min(Math.max(limit, 1), MAX_LIMIT);
        if (you.isEmpty()) {
            return new ActivityPage(List.of(), null);
        }
        // One more than asked for, to learn whether there is a next page without a count query.
        List<ActivityLog> found = logs.findByCircleIdInAndIdLessThanOrderByIdDesc(
                you.keySet(), before == null ? Long.MAX_VALUE : before, PageRequest.of(0, size + 1));
        boolean more = found.size() > size;
        List<ActivityLog> shown = more ? found.subList(0, size) : found;

        Map<Long, String> memberNames = members.findByCircleIdIn(you.keySet()).stream()
                .collect(Collectors.toMap(CircleMember::getId, CircleMember::getDisplayName, (x, y) -> x));
        Set<Long> restorable = restorable(shown, you);

        List<Activity> items = shown.stream()
                .map(log -> {
                    Long actorId = log.getActorMemberId();
                    Actor actor = actorId == null
                            ? null
                            : new Actor(
                                    actorId, memberNames.getOrDefault(actorId, "Someone"),
                                    actorId.equals(you.get(log.getCircleId()).getId()));
                    return new Activity(
                            log.getId(), log.getCircleId(), circleNames.get(log.getCircleId()), log.getType(), actor,
                            log.getEntityType(), log.getEntityId(), log.getDetails(), restorable.contains(log.getId()),
                            log.getCreatedAt());
                })
                .toList();
        return new ActivityPage(items, more ? shown.get(shown.size() - 1).getId() : null);
    }

    /**
     * The ids of the entries on this page that should offer "Restore": the newest deletion
     * entry of an expense or settlement that is still deleted, where the caller is that
     * circle's admin or the person who created the thing.
     */
    private Set<Long> restorable(List<ActivityLog> shown, Map<Long, CircleMember> you) {
        Set<Long> result = new HashSet<>();
        result.addAll(restorable(shown, you, Type.EXPENSE_DELETED, "expenses"));
        result.addAll(restorable(shown, you, Type.SETTLEMENT_DELETED, "settlements"));
        return result;
    }

    private Set<Long> restorable(List<ActivityLog> shown, Map<Long, CircleMember> you, Type deletion, String table) {
        List<ActivityLog> deletions =
                shown.stream().filter(l -> l.getType() == deletion && l.getEntityId() != null).toList();
        if (deletions.isEmpty()) {
            return Set.of();
        }
        Collection<Long> entityIds = deletions.stream().map(ActivityLog::getEntityId).collect(Collectors.toSet());
        MapSqlParameterSource params = new MapSqlParameterSource("ids", entityIds).addValue("type", deletion.name());

        // Who created each one, for those that are still deleted. The table name is one of two constants above.
        Map<Long, Long> creatorOfStillDeleted = new HashMap<>();
        jdbc.query(
                "SELECT id, created_by_member_id FROM " + table + " WHERE id IN (:ids) AND deleted_at IS NOT NULL",
                params,
                row -> {
                    creatorOfStillDeleted.put(row.getLong("id"), row.getLong("created_by_member_id"));
                });
        // An expense deleted, restored and deleted again has two deletion entries; only the newest counts.
        Map<Long, Long> newestDeletion = new HashMap<>();
        jdbc.query(
                "SELECT entity_id, MAX(id) AS newest FROM activity_logs"
                        + " WHERE type = :type AND entity_id IN (:ids) GROUP BY entity_id",
                params,
                row -> {
                    newestDeletion.put(row.getLong("entity_id"), row.getLong("newest"));
                });

        return deletions.stream()
                .filter(log -> log.getId().equals(newestDeletion.get(log.getEntityId())))
                .filter(log -> {
                    Long creator = creatorOfStillDeleted.get(log.getEntityId());
                    CircleMember me = you.get(log.getCircleId());
                    return creator != null && (me.isAdmin() || creator.equals(me.getId()));
                })
                .map(ActivityLog::getId)
                .collect(Collectors.toSet());
    }
}
