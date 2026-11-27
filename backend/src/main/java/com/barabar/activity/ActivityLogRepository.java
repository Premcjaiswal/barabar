package com.barabar.activity;

import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ActivityLogRepository extends JpaRepository<ActivityLog, Long> {

    /** Newest first, starting below a given id: ids only grow, so this pages without skipping or repeating. */
    List<ActivityLog> findByCircleIdInAndIdLessThanOrderByIdDesc(Collection<Long> circleIds, Long before, Pageable pageable);
}
