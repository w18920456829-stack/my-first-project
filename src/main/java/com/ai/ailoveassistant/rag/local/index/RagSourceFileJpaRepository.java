package com.ai.ailoveassistant.rag.local.index;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RagSourceFileJpaRepository extends JpaRepository<RagSourceFileEntity, String> {
}
