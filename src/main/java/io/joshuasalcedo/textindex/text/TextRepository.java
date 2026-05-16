package io.joshuasalcedo.textindex.text;

import io.joshuasalcedo.textindex.valueobject.TextId;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Postgres-backed repository for the write side. {@code save} on a {@link Text} returned
 * by  also publishes any registered domain events
 * ({@link io.joshuasalcedo.textindex.valueobject.TextCreatedEvent}) — this is how the
 * Elasticsearch projection gets triggered.
 */
@Repository
public interface TextRepository extends JpaRepository<Text, TextId> {

	Optional<Text> findFirstByHash(String hash);

	Page<Text> findAllByOrderByCreatedAtDesc(Pageable pageable);
}