import axios from "axios";
import { API_BASE_URL } from "../config";
import { installRefreshInterceptor } from "./authRefresh";

const api = axios.create({
  baseURL: API_BASE_URL,
  headers: { "Content-Type": "application/json" },
  timeout: 15000,
});

installRefreshInterceptor(api);

export function endSession() {
  return api.post("/api/auth/logout", null, {
    withCredentials: true,
    headers: { "X-Session-Request": "1" },
  });
}

export default api;
