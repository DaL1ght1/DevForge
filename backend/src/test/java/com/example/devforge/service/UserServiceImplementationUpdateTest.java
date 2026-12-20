package com.example.devforge.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.example.devforge.config.keycloak.KeycloakAdminClient;
import com.example.devforge.dto.UserUpdateDto;
import com.example.devforge.entity.User;
import com.example.devforge.entity.UserRole;
import com.example.devforge.exception.IncorrectPasswordException;
import com.example.devforge.mapper.UserMapper;
import com.example.devforge.repository.UserRepository;
import com.example.devforge.service.implementation.UserServiceImplementation;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class UserServiceImplementationUpdateTest {

  private final UserRepository userRepository = mock(UserRepository.class);
  private final KeycloakAdminClient keycloak = mock(KeycloakAdminClient.class);
  private final UserMapper userMapper = mock(UserMapper.class);
  private final UserServiceImplementation service =
      new UserServiceImplementation(userRepository, keycloak, userMapper);

  private final UUID id = UUID.randomUUID();
  private final UUID keycloakId = UUID.randomUUID();
  private User user;

  @BeforeEach
  void setUp() {
    user =
        User.builder()
            .id(id)
            .keycloakId(keycloakId)
            .username("ada")
            .email("ada@example.com")
            .firstName("Ada")
            .lastName("Lovelace")
            .role(UserRole.DEVELOPER)
            .build();
    when(userRepository.findById(id)).thenReturn(Optional.of(user));
    when(userRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
    when(keycloak.hasPassword(keycloakId)).thenReturn(true);
  }

  private UserUpdateDto dto(String email, String password, String currentPassword) {
    return new UserUpdateDto("ada", email, "Ada", "Lovelace", password, currentPassword);
  }

  @Test
  void passwordChangeWithoutCurrentPasswordIsRejected() {
    assertThatThrownBy(
            () -> service.updateUser(keycloakId, id, dto("ada@example.com", "newSecret1", null)))
        .isInstanceOf(IncorrectPasswordException.class);
    verify(keycloak, never()).resetPassword(any(), any());
    verify(keycloak, never()).updateUser(any(), any(), any(), any(), any());
  }

  @Test
  void passwordChangeWithWrongCurrentPasswordIsRejected() {
    when(keycloak.verifyPassword("ada", "wrong")).thenReturn(false);
    assertThatThrownBy(
            () -> service.updateUser(keycloakId, id, dto("ada@example.com", "newSecret1", "wrong")))
        .isInstanceOf(IncorrectPasswordException.class);
    verify(keycloak, never()).resetPassword(any(), any());
  }

  @Test
  void passwordChangeWithCorrectCurrentPasswordSucceeds() {
    when(keycloak.verifyPassword("ada", "oldSecret1")).thenReturn(true);
    service.updateUser(keycloakId, id, dto("ada@example.com", "newSecret1", "oldSecret1"));
    verify(keycloak).resetPassword(keycloakId, "newSecret1");
  }

  @Test
  void emailChangeRequiresCurrentPassword() {
    assertThatThrownBy(() -> service.updateUser(keycloakId, id, dto("eve@example.com", null, null)))
        .isInstanceOf(IncorrectPasswordException.class);
    verify(keycloak, never()).updateUser(any(), any(), any(), any(), any());
  }

  @Test
  void nameChangeDoesNotRequireCurrentPassword() {
    service.updateUser(
        keycloakId,
        id,
        new UserUpdateDto("ada", "ada@example.com", "Augusta", "Lovelace", null, null));
    verify(keycloak, never()).verifyPassword(any(), any());
    verify(keycloak).updateUser(keycloakId, "ada", "ada@example.com", "Augusta", "Lovelace");
  }

  @Test
  void socialOnlyAccountCanSetFirstPasswordWithoutCurrentPassword() {
    when(keycloak.hasPassword(keycloakId)).thenReturn(false);
    service.updateUser(keycloakId, id, dto("ada@example.com", "newSecret1", null));
    verify(keycloak, never()).verifyPassword(any(), any());
    verify(keycloak).resetPassword(keycloakId, "newSecret1");
  }
}
