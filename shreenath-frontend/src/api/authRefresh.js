import axios from "axios";
import { API_BASE_URL } from "../config";

const API_ORIGIN = new URL(API_BASE_URL).origin;
const NON_REFRESHABLE_AUTH_PATHS = new Set([
  "/api/auth/login",
  "/api/auth/signin",
  "/api/auth/register",
  "/api/auth/send-registration-otp",
  "/api/auth/forgot-password",
  "/api/auth/reset-password",
  "/api/auth/refresh",
  "/api/auth/logout",
]);
let refreshPromise = null;

export function isApiRequest(url) {
  try {
    const parsed = new URL(url, window.location.origin);
    return parsed.origin === API_ORIGIN && parsed.pathname.startsWith("/api/");
  } catch {
    return false;
  }
}

export function canRefreshRequest(url) {
  try {
    const parsed = new URL(url, window.location.origin);
    return isApiRequest(parsed.href) && !NON_REFRESHABLE_AUTH_PATHS.has(parsed.pathname);
  } catch {
    return false;
  }
}

export function clearAuthAndRedirect() {
  localStorage.removeItem("token");
  localStorage.removeItem("refreshToken");
  localStorage.removeItem("user");
  localStorage.removeItem("userId");
  if (window.location.pathname !== "/login") window.location.href = "/login";
}

export function refreshAccessToken() {
  if (refreshPromise) return refreshPromise;
  const refreshToken = localStorage.getItem("refreshToken");
  if (!refreshToken) {
    clearAuthAndRedirect();
    return Promise.reject(new Error("No refresh token is available."));
  }

  refreshPromise = axios
    .post(`${API_BASE_URL}/api/auth/refresh`, { refreshToken })
    .then(({ data }) => {
      if (!data?.token) throw new Error("Refresh response did not include an access token.");
      localStorage.setItem("token", data.token);
      return data.token;
    })
    .catch((error) => {
      clearAuthAndRedirect();
      throw error;
    })
    .finally(() => { refreshPromise = null; });
  return refreshPromise;
}

export function installRefreshInterceptor(client) {
  client.interceptors.request.use((config) => {
    const token = localStorage.getItem("token");
    const requestUrl = config.url ? new URL(config.url, config.baseURL || API_BASE_URL).href : "";
    if (token && isApiRequest(requestUrl)) {
      config.headers = config.headers || {};
      config.headers.Authorization = `Bearer ${token}`;
    }
    return config;
  });

  client.interceptors.response.use((response) => response, async (error) => {
    const config = error.config;
    const requestUrl = config?.url ? new URL(config.url, config.baseURL || API_BASE_URL).href : "";
    if (error.response?.status !== 401 || !config || config._authRetry || !canRefreshRequest(requestUrl)) {
      return Promise.reject(error);
    }

    config._authRetry = true;
    try {
      const token = await refreshAccessToken();
      config.headers = config.headers || {};
      config.headers.Authorization = `Bearer ${token}`;
      return client(config);
    } catch (refreshError) {
      return Promise.reject(refreshError);
    }
  });
}
