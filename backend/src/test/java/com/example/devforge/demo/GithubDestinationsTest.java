package com.example.devforge.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.example.devforge.entity.GithubAccountType;
import com.example.devforge.entity.GithubInstallation;
import com.example.devforge.entity.GithubInstallationStatus;
import com.example.devforge.entity.Workspace;
import com.example.devforge.exception.GithubNotConnectedException;
import com.example.devforge.repository.GithubInstallationRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class GithubDestinationsTest {

  private static final DemoProperties OFF = new DemoProperties(false, 0, null, 0, null, 0);
  private static final DemoProperties ON =
      new DemoProperties(true, 4242, "devforge-demo", 0, null, 0);
  private static final UUID SERVICE = UUID.fromString("1a2b3c4d-0000-0000-0000-000000000000");

  private final GithubInstallationRepository installations =
      mock(GithubInstallationRepository.class);
  private final Workspace workspace = Workspace.builder().id(UUID.randomUUID()).build();

  @Test
  void usesTheWorkspaceInstallationOutsideTheDemo() {
    given(
            installations.findFirstByWorkspaceIdAndStatusOrderByCreatedAtAsc(
                workspace.getId(), GithubInstallationStatus.ACTIVE))
        .willReturn(Optional.of(installation(77, "acme")));

    GithubDestinations.Destination destination =
        new GithubDestinations(OFF, installations).forWorkspace(workspace, "connect");

    assertThat(destination).isEqualTo(new GithubDestinations.Destination(77, "acme", true, false));
    assertThat(new GithubDestinations(OFF, installations).repositoryName("orders", SERVICE))
        .isNull();
  }

  @Test
  void refusesWithoutAnInstallationOutsideTheDemo() {
    given(
            installations.findFirstByWorkspaceIdAndStatusOrderByCreatedAtAsc(
                workspace.getId(), GithubInstallationStatus.ACTIVE))
        .willReturn(Optional.empty());

    assertThatThrownBy(
            () -> new GithubDestinations(OFF, installations).forWorkspace(workspace, "connect"))
        .isInstanceOf(GithubNotConnectedException.class)
        .hasMessage("connect");
  }

  @Test
  void sendsEveryRepositoryToTheDemoOrganizationUnderADistinctName() {
    GithubDestinations destinations = new GithubDestinations(ON, installations);

    assertThat(destinations.forWorkspace(workspace, "connect"))
        .isEqualTo(new GithubDestinations.Destination(4242, "devforge-demo", true, true));
    assertThat(destinations.repositoryName("orders", SERVICE)).isEqualTo("orders-1a2b3c");
    assertThat(destinations.repositoryName("x".repeat(100), SERVICE))
        .hasSize(100)
        .endsWith("-1a2b3c");
    assertThat(destinations.forInstallation(4242, workspace.getId()))
        .contains(new GithubDestinations.Destination(4242, "devforge-demo", true, true));
    verifyNoInteractions(installations);
  }

  @Test
  void teardownOnlyUsesAnInstallationOfTheSameWorkspace() {
    GithubInstallation other = installation(77, "acme");
    other.setWorkspace(Workspace.builder().id(UUID.randomUUID()).build());
    given(installations.findByInstallationId(77)).willReturn(Optional.of(other));

    assertThat(new GithubDestinations(OFF, installations).forInstallation(77, workspace.getId()))
        .isEmpty();
  }

  private GithubInstallation installation(long id, String login) {
    GithubInstallation installation = new GithubInstallation();
    installation.setInstallationId(id);
    installation.setAccountLogin(login);
    installation.setAccountType(GithubAccountType.ORGANIZATION);
    installation.setStatus(GithubInstallationStatus.ACTIVE);
    installation.setWorkspace(workspace);
    return installation;
  }
}
