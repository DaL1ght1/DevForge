package com.example.devforge.mapper;

import com.example.devforge.dto.AppTemplateResponse;
import com.example.devforge.dto.TemplateVersionResponse;
import com.example.devforge.entity.AppTemplate;
import com.example.devforge.entity.TemplateVersion;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.ReportingPolicy;

@Mapper(
    unmappedTargetPolicy = ReportingPolicy.IGNORE,
    componentModel = MappingConstants.ComponentModel.SPRING)
public interface AppTemplateMapper {

  @Mapping(target = "workspaceId", source = "workspace.id")
  AppTemplateResponse toResponse(AppTemplate appTemplate);

  TemplateVersionResponse toResponse(TemplateVersion version);
}
