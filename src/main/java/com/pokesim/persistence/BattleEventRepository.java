package com.pokesim.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BattleEventRepository extends JpaRepository<BattleEventEntity, Long> {
    List<BattleEventEntity> findByBattleIdOrderById(UUID battleId);

    Page<BattleEventEntity> findByBattleId(UUID battleId, Pageable pageable);
}
