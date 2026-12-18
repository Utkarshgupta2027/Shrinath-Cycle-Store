import { getAccessToken } from "../utils/auth";
import { canRefreshRequest, isApiRequest, refreshAccessToken } from "./authRefresh";

const nativeFetch = window.fetch.bind(window);

export default function apiFetch(input, init = {}) {
  const url = typeof input === "string" ? input : input?.url;
  if (!url || !isApiRequest(url)) return nativeFetch(input, init);

  const headers = new Headers(init.headers || (typeof input !== "string" ? input.headers : undefined));
  if (!headers.has("Accept")) headers.set("Accept", "application/json, */*;q=0.8");
  const token = getAccessToken();
  if (token && !headers.has("Authorization")) headers.set("Authorization", `Bearer ${token}`);

  const requestInit = { ...init, headers };
  const retryInput = typeof input === "string" ? input : input.clone();
  return nativeFetch(input, requestInit).then(async (response) => {
    if (!token || response.status !== 401 || !canRefreshRequest(url)) return response;

    try {
      const refreshedToken = await refreshAccessToken();
      const retryHeaders = new Headers(requestInit.headers);
      retryHeaders.set("Authorization", `Bearer ${refreshedToken}`);
      return nativeFetch(retryInput, { ...requestInit, headers: retryHeaders });
    } catch {
      return response;
    }
  });
}
