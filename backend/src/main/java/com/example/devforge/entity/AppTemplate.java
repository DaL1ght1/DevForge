package com.example.devforge.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

@Table(name = "app_template")
@Entity
@Getter
@Setter
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class AppTemplate {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "name", nullable = false, length = 20)
  private String name;

  @Column(name = "stable_key", nullable = false, length = 100)
  private String stableKey;

  @Enumerated(EnumType.STRING)
  @Column(name = "language", nullable = false, length = 30)
  private TemplateLanguage language;

  @Enumerated(EnumType.STRING)
  @Column(name = "framework", nullable = false, length = 50)
  private TemplateFramework framework;

  @Enumerated(EnumType.STRING)
  @Column(name = "build_tool", nullable = false, length = 30)
  private BuildTool buildTool;

  @Column(name = "description", length = 300)
  private String description;

  @Column(name = "logo", length = 30)
  private String logo;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "workspace_id")
  private Workspace workspace;

  @Enumerated(EnumType.STRING)
  @Column(name = "visibility", nullable = false, length = 10)
  @Builder.Default
  private TemplateVisibility visibility = TemplateVisibility.PUBLIC;

  @Enumerated(EnumType.STRING)
  @Column(name = "source_type", nullable = false, length = 10)
  @Builder.Default
  private TemplateSourceType sourceType = TemplateSourceType.BUILTIN;

  @Column(name = "source_repo", length = 200)
  private String sourceRepo;

  @Column(name = "source_ref", length = 200)
  private String sourceRef;

  @Column(name = "source_path", length = 500)
  private String sourcePath;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "created_by")
  private User createdBy;

  @Column(name = "database_type", length = 20)
  private String databaseType;

  @Column(name = "created_at", nullable = false)
  @CreationTimestamp
  private Instant createdAt;

  @OneToMany(mappedBy = "template", cascade = CascadeType.ALL, orphanRemoval = true)
  @Builder.Default
  private List<TemplateVersion> versions = new ArrayList<>();

  public boolean isShared() {
    return workspace == null || visibility == TemplateVisibility.PUBLIC;
  }
}
