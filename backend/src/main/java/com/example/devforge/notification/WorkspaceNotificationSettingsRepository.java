package com.example.devforge.notification;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkspaceNotificationSettingsRepository
    extends JpaRepository<WorkspaceNotificationSettings, UUID> {}
