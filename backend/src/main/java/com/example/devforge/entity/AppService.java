package com.example.devforge.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.Pattern;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

@Table(
    name = "app_service",
    uniqueConstraints = {
      @UniqueConstraint(
          name = "uk_app_service_workspace_name",
          columnNames = {"workspace_id", "name"}),
      @UniqueConstraint(
          name = "uk_app_service_repository_url",
          columnNames = {"repository_url"})
    })
@Entity
@Getter
@Setter
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class AppService {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "name", nullable = false, length = 20)
  @Pattern(
      regexp = "^[a-z0-9-]{3,20}$",
      message =
          "Service name must be 3-20 characters long and contain only lowercase letters, numbers, and hyphens")
  private String name;

  @Column(name = "description")
  private String description;

  @Column(name = "repository_url", unique = true)
  private String repositoryUrl;

  @Column(name = "repository_owner", length = 100)
  private String repositoryOwner;

  @Column(name = "repository_id")
  private Long repositoryId;

  @Enumerated(EnumType.STRING)
  @Column(name = "delete_mode", length = 20)
  private ProvisioningAction deleteMode;

  @Column(name = "failure_reason", length = 2000)
  private String failureReason;

  @Column(name = "status", nullable = false)
  @Builder.Default
  @Enumerated(EnumType.STRING)
  private ServiceStatus status = ServiceStatus.CREATING;

  @Column(name = "created_at", nullable = false)
  @CreationTimestamp
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  @UpdateTimestamp
  private Instant updatedAt;

  @OneToMany(mappedBy = "service", cascade = CascadeType.ALL, orphanRemoval = true)
  @Builder.Default
  private List<AppDeployment> deployments = new ArrayList<>();

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "template_version_id", nullable = false)
  private TemplateVersion templateVersion;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "owner_id", nullable = false)
  private User owner;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "workspace_id", nullable = false)
  private Workspace workspace;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "application_id")
  private Application application;

  @Column(name = "port")
  private Integer port;

  @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.LONGVARCHAR)
  @Column(name = "selection", columnDefinition = "TEXT")
  private String selection;

  @Column(name = "update_pull_request_url", length = 500)
  private String updatePullRequestUrl;

  @Column(name = "update_pull_request_version", length = 100)
  private String updatePullRequestVersion;

  @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.LONGVARCHAR)
  @Column(name = "repository_warnings", columnDefinition = "TEXT")
  private String repositoryWarnings;
}
