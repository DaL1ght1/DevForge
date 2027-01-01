package com.example.devforge.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

@Entity
@org.hibernate.annotations.FilterDef(
    name = com.example.devforge.token.TokenWorkspaceFilter.NAME,
    autoEnabled = true,
    applyToLoadByKey = true,
    defaultCondition = "(:unscoped or workspace_id = :workspaceId)",
    parameters = {
      @org.hibernate.annotations.ParamDef(
          name = "unscoped",
          type = Boolean.class,
          resolver = com.example.devforge.token.TokenWorkspaceFilter.Unscoped.class),
      @org.hibernate.annotations.ParamDef(
          name = "workspaceId",
          type = UUID.class,
          resolver = com.example.devforge.token.TokenWorkspaceFilter.Workspace.class)
    })
@org.hibernate.annotations.Filter(name = com.example.devforge.token.TokenWorkspaceFilter.NAME)
@Table(
    name = "workspace_member",
    uniqueConstraints =
        @UniqueConstraint(
            name = "uk_workspace_member",
            columnNames = {"workspace_id", "user_id"}))
@Getter
@Setter
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class WorkspaceMember {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "workspace_id", nullable = false, updatable = false)
  private Workspace workspace;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "user_id", nullable = false, updatable = false)
  private User user;

  @Enumerated(EnumType.STRING)
  @Column(name = "role", nullable = false, length = 20)
  private WorkspaceRole role;

  @Column(name = "created_at", nullable = false)
  @CreationTimestamp
  private Instant createdAt;
}
