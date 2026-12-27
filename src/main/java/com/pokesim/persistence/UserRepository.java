package com.pokesim.persistence;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<UserEntity, UUID> {
    Optional<UserEntity> findByUsername(String username);

    boolean existsByUsername(String username);

    /** Always locks in the same order, so two battles between the same players cannot wait for each other forever. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from UserEntity u where u.id in :ids order by u.id")
    List<UserEntity> lockForRating(@Param("ids") Collection<UUID> ids);

    @Query("select u from UserEntity u where u.wins + u.losses + u.draws > 0 order by u.rating desc, u.wins desc, u.username")
    Page<UserEntity> findRated(Pageable pageable);

    @Query("select count(u) from UserEntity u where u.wins + u.losses + u.draws > 0 and u.rating > :rating")
    long countRatedAbove(@Param("rating") int rating);
}
