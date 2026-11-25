package ru.clinic.repairs.repair.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface IdempotencyRepository extends JpaRepository<IdempotencyEntity, Long> {

    Optional<IdempotencyEntity> findByActorAndIdempotencyKey(String actor, String idempotencyKey);
}
