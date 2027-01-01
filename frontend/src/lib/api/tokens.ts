import { api } from "./client";
import type {
  ApiTokenResponse,
  CreateApiTokenRequest,
  CreatedApiTokenResponse,
} from "@/types/api";

export const tokensApi = {
  list(): Promise<ApiTokenResponse[]> {
    return api.get<ApiTokenResponse[]>("/tokens");
  },

  create(body: CreateApiTokenRequest): Promise<CreatedApiTokenResponse> {
    return api.post<CreatedApiTokenResponse>("/tokens", body);
  },

  revoke(id: string): Promise<void> {
    return api.delete<void>(`/tokens/${encodeURIComponent(id)}`);
  },
};
