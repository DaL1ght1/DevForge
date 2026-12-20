package com.example.devforge.service;

import com.example.devforge.dto.AppServiceCreationDto;
import com.example.devforge.entity.AppService;
import java.util.UUID;
import org.springframework.data.domain.Page;

public interface AppServiceService {

  AppService createService(UUID userId, AppServiceCreationDto appService);

  Page<AppService> listServices(
      UUID keycloakId, boolean admin, UUID workspaceId, int page, int size);

  AppService getService(UUID id, UUID keycloakId, boolean admin);

  AppService retryService(UUID userKeycloakId, UUID serviceId);

  DeleteOutcome deleteService(UUID userKeycloakId, UUID serviceId, boolean permanent);

  enum DeleteOutcome {
    REMOVED,
    QUEUED
  }
}
