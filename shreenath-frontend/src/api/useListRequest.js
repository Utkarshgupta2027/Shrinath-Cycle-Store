import { useCallback, useEffect, useRef, useState } from "react";
import apiFetch from "./apiFetch";

export default function useListRequest(url) {
  const [items, setItems] = useState([]);
  const [status, setStatus] = useState(url ? "loading" : "idle");
  const current = useRef(null);

  const cancel = useCallback(() => {
    const request = current.current;
    if (!request) return;
    current.current = null;
    clearTimeout(request.timer);
    request.controller.abort();
  }, []);

  const load = useCallback((target, { debounceMs = 0, retries = 0, onSuccess } = {}) => {
    // Invalidate immediately, even while the next search is still debouncing.
    cancel();
    const request = { controller: new AbortController(), timer: null };
    current.current = request;
    setStatus("loading");

    async function attempt(count) {
      if (current.current !== request) return;
      let data;
      let retryable = true;
      try {
        const response = await apiFetch(target, { signal: request.controller.signal });
        if (!response.ok) {
          retryable = response.status >= 500 || [408, 429].includes(response.status);
          throw new Error(`HTTP ${response.status}`);
        }
        retryable = false;
        data = await response.json();
        if (!Array.isArray(data)) throw new Error("Expected a list");
      } catch {
        if (current.current !== request) return;
        if (retryable && count < retries) {
          const delay = Math.min(2000 * 2 ** count, 32000);
          request.timer = setTimeout(() => attempt(count + 1), delay);
        } else {
          setStatus("error");
        }
        return;
      }
      // Abort alone cannot prevent an already-resolved response from committing.
      if (current.current !== request) return;
      setItems(data);
      setStatus("success");
      onSuccess?.(data);
    }

    if (debounceMs) request.timer = setTimeout(() => attempt(0), debounceMs);
    else attempt(0);
  }, [cancel]);

  useEffect(() => {
    if (url) load(url);
    return cancel;
  }, [url, load, cancel]);

  return { items, setItems, status, load, retry: () => load(url) };
}
