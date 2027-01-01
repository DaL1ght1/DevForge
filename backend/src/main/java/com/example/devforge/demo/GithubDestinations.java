package com.example.devforge.demo;

import com.example.devforge.entity.GithubAccountType;
import com.example.devforge.entity.GithubInstallation;
import com.example.devforge.entity.GithubInstallationStatus;
import com.example.devforge.entity.Workspace;
import com.example.devforge.exception.GithubNotConnectedException;
import com.example.devforge.repository.GithubInstallationRepository;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Decides where repositories are created. Normally that is the workspace's own verified GitHub App
 * installation. In the hosted demo, every repository goes to one demo organization instead, under a
 * name made distinct by the service ID, because all visitors share that organization.
 */
@Component
@RequiredArgsConstructor
public class GithubDestinations {

  private static final int MAX_REPOSITORY_NAME = 100;
  private static final int SUFFIX_LENGTH = 6;

  private final DemoProperties demo;
  private final GithubInstallationRepository installations;

  public record Destination(
      long installationId, String accountLogin, boolean organization, boolean demo) {

    public String ownerType() {
      return organization ? "Organization" : "User";
    }
  }

  public Destination forWorkspace(Workspace workspace, String notConnectedMessage) {
    if (demo.enabled()) {
      return demoDestination();
    }
    return installations
        .findFirstByWorkspaceIdAndStatusOrderByCreatedAtAsc(
            workspace.getId(), GithubInstallationStatus.ACTIVE)
        .map(GithubDestinations::of)
        .orElseThrow(() -> new GithubNotConnectedException(notConnectedMessage));
  }

  /** The destination a repository was created in, if it can still be reached. */
  public Optional<Destination> forInstallation(long installationId, UUID workspaceId) {
    if (demo.enabled() && installationId == demo.installationId()) {
      return Optional.of(demoDestination());
    }
    return installations
        .findByInstallationId(installationId)
        .filter(i -> i.getStatus() == GithubInstallationStatus.ACTIVE)
        .filter(i -> i.getWorkspace().getId().equals(workspaceId))
        .map(GithubDestinations::of);
  }

  /** The repository name for a new service, or null to use the service name as it is. */
  public String repositoryName(String serviceName, UUID serviceId) {
    if (!demo.enabled()) {
      return null;
    }
    String suffix = "-" + serviceId.toString().replace("-", "").substring(0, SUFFIX_LENGTH);
    String base =
        serviceName.length() + suffix.length() > MAX_REPOSITORY_NAME
            ? serviceName.substring(0, MAX_REPOSITORY_NAME - suffix.length())
            : serviceName;
    return base + suffix;
  }

  public boolean demoMode() {
    return demo.enabled();
  }

  private Destination demoDestination() {
    return new Destination(demo.installationId(), demo.githubOrg(), true, true);
  }

  private static Destination of(GithubInstallation installation) {
    return new Destination(
        installation.getInstallationId(),
        installation.getAccountLogin(),
        installation.getAccountType() == GithubAccountType.ORGANIZATION,
        false);
  }
}
