package com.example.devforge.mapper;

import com.example.devforge.dto.AppServiceCreationDto;
import com.example.devforge.dto.AppServiceResponse;
import com.example.devforge.entity.AppService;
import org.mapstruct.*;

@Mapper(
    unmappedTargetPolicy = ReportingPolicy.IGNORE,
    componentModel = MappingConstants.ComponentModel.SPRING)
public interface AppServiceMapper {

  AppService toEntity(AppServiceCreationDto appServiceCreationDto);

  @Mapping(target = "repositoryWarnings", expression = "java(warnings(appService))")
  AppServiceResponse toResponse(AppService appService);

  default java.util.List<String> warnings(AppService appService) {
    String value = appService.getRepositoryWarnings();
    return value == null || value.isBlank()
        ? java.util.List.of()
        : java.util.List.of(value.split("\n"));
  }
}
