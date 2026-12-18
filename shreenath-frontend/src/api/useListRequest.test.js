import { act, renderHook, waitFor } from "@testing-library/react";
import apiFetch from "./apiFetch";
import useListRequest from "./useListRequest";

jest.mock("./apiFetch", () => jest.fn());
const ok = (data) => ({ ok: true, json: async () => data });

beforeEach(() => {
  jest.useFakeTimers();
  apiFetch.mockReset();
});
afterEach(() => jest.useRealTimers());

test("a late response cannot overwrite a newer search or emit stale analytics", async () => {
  let resolveOld;
  const onSuccess = jest.fn();
  apiFetch.mockReturnValueOnce(new Promise(resolve => { resolveOld = resolve; }))
    .mockResolvedValueOnce(ok(["new"]));
  const { result } = renderHook(() => useListRequest());
  act(() => result.current.load("old", { onSuccess }));
  const signal = apiFetch.mock.calls[0][1].signal;
  act(() => result.current.load("new", { debounceMs: 350, onSuccess }));
  expect(signal.aborted).toBe(true);
  expect(apiFetch).toHaveBeenCalledTimes(1);
  await act(async () => { jest.advanceTimersByTime(350); });
  await act(async () => { resolveOld(ok(["old"])); });
  expect(result.current.items).toEqual(["new"]);
  expect(onSuccess).toHaveBeenCalledTimes(1);
  expect(onSuccess).toHaveBeenCalledWith(["new"]);
});

test("changing filters cancels pending retries and unmount cancels debounce", async () => {
  apiFetch.mockRejectedValue(new Error("offline"));
  const { result, unmount } = renderHook(() => useListRequest());
  await act(async () => result.current.load("old", { retries: 5 }));
  expect(result.current.status).toBe("loading");
  act(() => result.current.load("new", { debounceMs: 350 }));
  await act(async () => { jest.advanceTimersByTime(3000); });
  expect(apiFetch.mock.calls.map(([url]) => url)).toEqual(["old", "new"]);
  act(() => result.current.load("cancelled", { debounceMs: 350 }));
  unmount();
  jest.runAllTimers();
  expect(apiFetch).toHaveBeenCalledTimes(2);
});

test("transient failures retry until the configured limit and then show an error", async () => {
  apiFetch.mockResolvedValue({ ok: false, status: 503 });
  const { result } = renderHook(() => useListRequest());
  await act(async () => result.current.load("products", { retries: 1 }));
  await act(async () => { jest.advanceTimersByTime(2000); });
  expect(apiFetch).toHaveBeenCalledTimes(2);
  expect(result.current.status).toBe("error");
});

test.each([new Error("offline"), { ok: false, status: 500 }, ok({})])(
  "list failure is distinct from a successful empty retry (%p)", async failure => {
    if (failure instanceof Error) apiFetch.mockRejectedValueOnce(failure);
    else apiFetch.mockResolvedValueOnce(failure);
    apiFetch.mockResolvedValueOnce(ok([]));
    const { result } = renderHook(() => useListRequest("recommendations"));
    await waitFor(() => expect(result.current.status).toBe("error"));
    await act(async () => result.current.retry());
    expect(result.current.status).toBe("success");
    expect(result.current.items).toEqual([]);
  }
);
