import { api } from "./client";
import {
  AppTemplateResponse,
  Page,
  TemplateFilter,
  TemplateFramework,
  TemplateLanguage,
  TemplateOptionsResponse,
  TemplateScope,
  TemplateImportJobResponse,
  TemplateImportRequest,
  TemplateSynchronizationResult,
  TemplateUploadResponse,
  TemplateVersionResponse,
  TemplateVisibility,
} from "@/types/api";

export const templatesApi = {
  sync(): Promise<TemplateSynchronizationResult> {
    return api.post<TemplateSynchronizationResult>("/admin/templates/sync");
  },

  get(id: string): Promise<AppTemplateResponse> {
    return api.get<AppTemplateResponse>(`/templates/${encodeURIComponent(id)}`);
  },

  versions(id: string): Promise<TemplateVersionResponse[]> {
    return api.get<TemplateVersionResponse[]>(
      `/templates/${encodeURIComponent(id)}/versions`,
    );
  },

  publish(id: string, versionId: string): Promise<TemplateVersionResponse> {
    return api.post<TemplateVersionResponse>(
      `/templates/${encodeURIComponent(id)}/versions/${encodeURIComponent(versionId)}/publish`,
    );
  },

  deprecate(id: string, versionId: string): Promise<TemplateVersionResponse> {
    return api.post<TemplateVersionResponse>(
      `/templates/${encodeURIComponent(id)}/versions/${encodeURIComponent(versionId)}/deprecate`,
    );
  },

  setVisibility(
    id: string,
    visibility: Exclude<TemplateVisibility, "REVIEW">,
  ): Promise<AppTemplateResponse> {
    return api.put<AppTemplateResponse>(
      `/templates/${encodeURIComponent(id)}/visibility`,
      { visibility },
    );
  },

  upload(workspaceId: string, file: File): Promise<TemplateUploadResponse> {
    const form = new FormData();
    form.append("file", file);
    return api.postForm<TemplateUploadResponse>(
      `/workspaces/${encodeURIComponent(workspaceId)}/templates/upload`,
      form,
    );
  },

  importFromGithub(
    workspaceId: string,
    request: TemplateImportRequest,
  ): Promise<TemplateImportJobResponse> {
    return api.post<TemplateImportJobResponse>(
      `/workspaces/${encodeURIComponent(workspaceId)}/templates/import`,
      request,
    );
  },

  importStatus(
    workspaceId: string,
    jobId: string,
  ): Promise<TemplateImportJobResponse> {
    return api.get<TemplateImportJobResponse>(
      `/workspaces/${encodeURIComponent(workspaceId)}/templates/imports/${encodeURIComponent(jobId)}`,
    );
  },

  awaitingReview(page = 0, size = 20): Promise<Page<AppTemplateResponse>> {
    return api.get<Page<AppTemplateResponse>>(
      `/admin/templates/review?page=${page}&size=${size}`,
    );
  },

  review(id: string, approve: boolean): Promise<AppTemplateResponse> {
    return api.post<AppTemplateResponse>(
      `/admin/templates/${encodeURIComponent(id)}/review`,
      { approve },
    );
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
