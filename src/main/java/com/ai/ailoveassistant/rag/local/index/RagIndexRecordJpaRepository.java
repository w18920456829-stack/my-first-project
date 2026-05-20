package com.ai.ailoveassistant.rag.local.index;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Set;

public interface RagIndexRecordJpaRepository extends JpaRepository<RagIndexRecordEntity, String> {

    boolean existsByIndexKey(String indexKey);

    Set<RagIndexRecordEntity> findByIndexKeyIn(Iterable<String> indexKeys);

    List<RagIndexRecordEntity> findBySourceFile(String sourceFile);

    void deleteBySourceFile(String sourceFile);

    long count();
}
