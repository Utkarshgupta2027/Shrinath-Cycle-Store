import { getAccessToken, setAccessToken, clearStoredAuth } from "../utils/auth";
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
  clearStoredAuth();
  if (window.location.pathname !== "/login") window.location.href = "/login";
}

export function refreshAccessToken() {
  if (refreshPromise) return refreshPromise;
  const previous = getAccessToken();
  refreshPromise = axios
    .post(`${API_BASE_URL}/api/auth/refresh`, null, {
      withCredentials: true,
      headers: { "X-Session-Request": "1" },
      timeout: 15000,
    })
    .then(({ data }) => {
      if (!data?.token || getAccessToken() !== previous) throw new Error("Session changed or expired.");
      setAccessToken(data.token);
      return data.token;
    })
    .catch((error) => {
      if (previous && getAccessToken() === previous && error.response?.status === 401) clearAuthAndRedirect();
      throw error;
    })
    .finally(() => { refreshPromise = null; });
  return refreshPromise;
}

export function installRefreshInterceptor(client) {
  client.interceptors.request.use((config) => {
    const token = getAccessToken();
    const requestUrl = config.url ? new URL(config.url, config.baseURL || API_BASE_URL).href : "";
    if (isApiRequest(requestUrl) && new URL(requestUrl).pathname === "/api/auth/me/profile") {
      config.withCredentials = true;
    }
    if (token && isApiRequest(requestUrl)) {
      config.headers = config.headers || {};
      config.headers.Authorization = `Bearer ${token}`;
    }
    return config;
  });

  client.interceptors.response.use((response) => response, async (error) => {
    const config = error.config;
    const requestUrl = config?.url ? new URL(config.url, config.baseURL || API_BASE_URL).href : "";
    if (!getAccessToken() || error.response?.status !== 401 || !config || config._authRetry || !canRefreshRequest(requestUrl)) {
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
