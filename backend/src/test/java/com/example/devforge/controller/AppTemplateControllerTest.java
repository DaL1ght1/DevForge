package com.example.devforge.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.devforge.dto.AppTemplateResponse;
import com.example.devforge.dto.TemplateScope;
import com.example.devforge.entity.AppTemplate;
import com.example.devforge.entity.BuildTool;
import com.example.devforge.entity.TemplateFramework;
import com.example.devforge.entity.TemplateLanguage;
import com.example.devforge.entity.TemplateSourceType;
import com.example.devforge.entity.TemplateVisibility;
import com.example.devforge.mapper.AppTemplateMapper;
import com.example.devforge.service.AppTemplateService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@ExtendWith(MockitoExtension.class)
class AppTemplateControllerTest {

  @Mock private AppTemplateService appTemplateService;

  @Mock private AppTemplateMapper appTemplateMapper;

  @InjectMocks private AppTemplateController controller;

  private MockMvc mockMvc;
  private AppTemplateResponse response;

  @BeforeEach
  void setUp() {
    mockMvc =
        MockMvcBuilders.standaloneSetup(controller)
            .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
            .build();
    response =
        new AppTemplateResponse(
            UUID.randomUUID(),
            "Spring Boot",
            "Spring Boot service",
            "spring",
            TemplateLanguage.JAVA,
            TemplateFramework.SPRING_BOOT,
            BuildTool.MAVEN,
            null,
            TemplateVisibility.PUBLIC,
            TemplateSourceType.BUILTIN,
            null,
            null,
            null,
            null);
  }

  @Test
  void listsTemplatesWithPagination() throws Exception {
    UUID user = UUID.randomUUID();
    UUID workspace = UUID.randomUUID();
    Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject(user.toString()).build();
    when(appTemplateService.listTemplates(any(), any(), any(), any()))
        .thenReturn(new PageImpl<>(List.of()));

    controller.getAllTemplates(jwt, workspace, TemplateScope.ALL, 0, 500);

    verify(appTemplateService)
        .listTemplates(user, workspace, TemplateScope.ALL, PageRequest.of(0, 100));
  }

  @Test
  void filtersTemplatesByLanguage() {
    AppTemplate template =
        AppTemplate.builder()
            .name("Spring Boot")
            .stableKey("spring_Boot_Maven")
            .language(TemplateLanguage.JAVA)
            .framework(TemplateFramework.SPRING_BOOT)
            .buildTool(BuildTool.MAVEN)
            .build();
    when(appTemplateService.getTemplatesByLanguages(any(), any()))
        .thenReturn(new PageImpl<>(List.of(template)));
    when(appTemplateMapper.toResponse(template)).thenReturn(response);

    var page = controller.getTemplatesByLanguages(TemplateLanguage.JAVA, PageRequest.of(0, 5));

    verify(appTemplateService)
        .getTemplatesByLanguages(org.mockito.ArgumentMatchers.eq(TemplateLanguage.JAVA), any());
    org.assertj.core.api.Assertions.assertThat(page.getContent()).containsExactly(response);
  }

  @Test
  void rejectsUnknownLanguage() throws Exception {
    mockMvc
        .perform(get("/templates/by-languages/not-a-language"))
        .andExpect(status().isBadRequest());
  }
}
