import { api } from "./client";
import {
  AppTemplateResponse,
  Page,
  TemplateFilter,
  TemplateFramework,
  TemplateLanguage,
  TemplateOptionsResponse,
  TemplateScope,
  TemplateSynchronizationResult,
} from "@/types/api";

export const templatesApi = {
  sync(): Promise<TemplateSynchronizationResult> {
    return api.post<TemplateSynchronizationResult>("/admin/templates/sync");
  },

  options(id: string): Promise<TemplateOptionsResponse> {
    return api.get<TemplateOptionsResponse>(
      `/templates/${encodeURIComponent(id)}/options`,
    );
  },

  list(
    page = 0,
    size = 50,
    workspaceId?: string,
    scope: TemplateScope = "ALL",
  ): Promise<Page<AppTemplateResponse>> {
    const params = new URLSearchParams({
      page: String(page),
      size: String(size),
      scope,
    });
    if (workspaceId) params.set("workspaceId", workspaceId);
    return api.get<Page<AppTemplateResponse>>(`/templates?${params}`);
  },
  getByLanguage(
    language: TemplateLanguage | string,
    page = 0,
    size = 50,
  ): Promise<Page<AppTemplateResponse>> {
    return api.get<Page<AppTemplateResponse>>(
      `/templates/by-languages/${encodeURIComponent(language)}?page=${page}&size=${size}`,
    );
  },

  getByFramework(
    framework: TemplateFramework | string,
    page = 0,
    size = 50,
  ): Promise<Page<AppTemplateResponse>> {
    return api.get<Page<AppTemplateResponse>>(
      `/templates/by-framework/${encodeURIComponent(framework)}?page=${page}&size=${size}`,
    );
  },

  async filter(
    filter: TemplateFilter,
    page = 0,
    size = 50,
  ): Promise<Page<AppTemplateResponse>> {
    const params = new URLSearchParams();
    params.set("page", String(page));
    params.set("size", String(size));
    if (filter.framework) params.set("framework", filter.framework);
    if (filter.buildTool) params.set("buildTool", filter.buildTool);

    try {
      return await api.post<Page<AppTemplateResponse>>(
        `/templates/filter?${params.toString()}`,
        filter,
      );
    } catch {
      return await api.get<Page<AppTemplateResponse>>(
        `/templates/filter?${params.toString()}`,
      );
    }
  },
};
