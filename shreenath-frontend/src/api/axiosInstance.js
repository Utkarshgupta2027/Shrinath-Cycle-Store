import axios from "axios";
import { API_BASE_URL } from "../config";
import { clearAuthAndRedirect, installRefreshInterceptor } from "./authRefresh";

const api = axios.create({
  baseURL: API_BASE_URL,
  headers: { "Content-Type": "application/json" },
  timeout: 15000,
});

installRefreshInterceptor(api);

export async function logout() {
  const refreshToken = localStorage.getItem("refreshToken");
  try {
    if (refreshToken) await api.post("/api/auth/logout", { refreshToken });
  } catch {
    // Server-side token invalidation is best-effort.
  } finally {
    clearAuthAndRedirect();
  }
}

export default api;
