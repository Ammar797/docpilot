package com.docpilot.generator.repository;

import com.docpilot.generator.model.GeneratedDoc;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface GeneratedDocRepository extends JpaRepository<GeneratedDoc, Long> {
    List<GeneratedDoc> findByScanId(Long scanId);
    Optional<GeneratedDoc> findByScanIdAndDocType(Long scanId, GeneratedDoc.DocType docType);
}
