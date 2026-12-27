package com.example.devforge.template;

import com.example.devforge.dto.TemplateData;
import com.example.devforge.entity.TemplateArtifact;
import com.example.devforge.repository.TemplateArtifactRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Stores each archive once by digest, so identical uploads and syncs cost nothing extra. */
@Component
@RequiredArgsConstructor
public class TemplateArtifacts {

  private final TemplateArtifactRepository artifacts;

  public void save(TemplateData data) {
    if (artifacts.existsById(data.artifactDigest())) return;
    artifacts.saveAndFlush(
        TemplateArtifact.builder()
            .digest(data.artifactDigest())
            .sizeBytes(data.artifactData().length)
            .data(data.artifactData())
            .build());
  }
}
