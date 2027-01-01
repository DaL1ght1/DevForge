package com.example.devforge.client;

import com.example.devforge.dto.RepositoryOptions;
import com.example.devforge.entity.WorkspaceRole;
import com.example.devforge.repository.GithubAccountRepository;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Turns creation options into the worker's repository extras. */
@Component
@RequiredArgsConstructor
public class RepositoryExtrasResolver {

  private final GithubAccountRepository accounts;

  public ProvisionerClient.RepositoryExtras resolve(RepositoryOptions options, UUID workspaceId) {
    if (options == null) return null;
    List<String> owners =
        options.codeOwners()
            ? accounts.findLoginsOfWorkspaceMembers(
                workspaceId, List.of(WorkspaceRole.OWNER, WorkspaceRole.ADMIN))
            : List.of();
    List<String> topics =
        options.topics() == null ? List.of() : options.topics().stream().distinct().toList();
    String branch = blankToNull(options.defaultBranch());
    String license = blankToNull(options.license());
    if (branch == null
        && !options.protectDefaultBranch()
        && topics.isEmpty()
        && license == null
        && owners.isEmpty()) {
      return null;
    }
    return new ProvisionerClient.RepositoryExtras(
        branch, options.protectDefaultBranch(), topics, license, null, owners);
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }
}
